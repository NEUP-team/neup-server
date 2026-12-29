package com.neup.server.reaction

import com.neup.server.comment.Comment
import com.neup.server.common.ApiException
import com.neup.server.common.CursorParser
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostRepository
import com.neup.server.sanction.SanctionService
import com.neup.server.sanction.ViolationTarget
import com.neup.server.user.UserRepository
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ReactionService(
    private val reactionRepository: ReactionRepository,
    private val postRepository: PostRepository,
    private val userRepository: UserRepository,
    private val sanctionService: SanctionService,
    private val clock: Clock
) {

    @Transactional
    fun recordThanks(recipientId: Long, actorId: Long, postId: Long) {
        reactionRepository.upsertThanks(recipientId, actorId, postId, clock.instant())
    }

    @Transactional
    fun cancelThanks(actorId: Long, postId: Long) {
        reactionRepository.cancelThanks(postId, actorId)
    }

    @Transactional
    fun recordComment(recipientId: Long, comment: Comment) {
        if (recipientId == comment.author.id) return
        val reaction = Reaction(
            recipientId = recipientId,
            actor = comment.author,
            post = postRepository.getReferenceById(comment.postId),
            type = ReactionType.COMMENT,
            comment = comment,
            createdAt = comment.createdAt
        )
        reactionRepository.save(reaction)
    }

    @Transactional(readOnly = true)
    fun getPage(recipientId: Long, cursor: String?, size: Int): ReactionListResponse {
        val cursorId = CursorParser.parseId(cursor)
        checkUserExists(recipientId)
        // 한 개를 더 읽어 다음 페이지가 있는지 압니다.
        val fetchSize = size + 1
        val reactions = reactionRepository.findPage(recipientId, cursorId, Limit.of(fetchSize))
        val pageReactions = reactions.take(size)
        val nextCursor = if (reactions.size > size) pageReactions.last().id.toString() else null
        val violationTargets = pageReactions.associateWith { findViolationTarget(it) }
        val violatedRules = sanctionService.findViolatedRules(recipientId, violationTargets.values.filterNotNull())
        val items = pageReactions.map { reaction ->
            ReactionResponse.from(reaction, violatedRules[violationTargets[reaction]])
        }
        return ReactionListResponse(items, nextCursor)
    }

    @Transactional(readOnly = true)
    fun getUnseenCount(recipientId: Long): UnseenReactionCountResponse {
        val lastSeenId = userRepository.findLastSeenReactionIdById(recipientId)
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val count = reactionRepository.countUnseen(recipientId, lastSeenId, MAX_UNSEEN_COUNT)
        return UnseenReactionCountResponse(count)
    }

    @Transactional
    fun markSeen(recipientId: Long) {
        checkUserExists(recipientId)
        val lastReactionId = reactionRepository.findMaxIdByRecipientId(recipientId) ?: return
        userRepository.raiseLastSeenReactionId(recipientId, lastReactionId)
    }

    @Transactional
    fun markRead(recipientId: Long, reactionId: Long) {
        checkUserExists(recipientId)
        // 남이 받은 것은 없는 것과 같은 응답으로 있는지조차 알리지 않습니다.
        if (!reactionRepository.existsVisible(reactionId, recipientId)) {
            throw ApiException(ErrorCode.REACTION_NOT_FOUND)
        }
        reactionRepository.markRead(reactionId, recipientId, clock.instant())
    }

    private fun findViolationTarget(reaction: Reaction): ViolationTarget? =
        if (reaction.type in RULE_TYPES) ViolationTarget(reaction.post.id, reaction.comment?.id) else null

    // 토큰은 맞지만 사용자가 없으면(지워지거나 탈퇴한 계정) 로그인부터 다시 하게 합니다.
    private fun checkUserExists(userId: Long) {
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
    }

    companion object {
        private const val MAX_UNSEEN_COUNT = 99
        private val RULE_TYPES = setOf(
            ReactionType.POST_HIDDEN,
            ReactionType.COMMENT_HIDDEN,
            ReactionType.WARNED,
            ReactionType.WRITE_SUSPENDED
        )
    }
}
