package com.neup.server.reaction

import com.neup.server.comment.Comment
import com.neup.server.common.ApiException
import com.neup.server.common.CursorParser
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostRepository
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
        // 한 개를 더 읽어 다음 페이지가 있는지 압니다.
        val fetchSize = size + 1
        val reactions = reactionRepository.findPage(recipientId, cursorId, Limit.of(fetchSize))
        val pageReactions = reactions.take(size)
        val nextCursor = if (reactions.size > size) pageReactions.last().id.toString() else null
        val items = pageReactions.map { reaction -> ReactionResponse.from(reaction) }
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
        if (!userRepository.existsById(recipientId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        val lastReactionId = reactionRepository.findMaxIdByRecipientId(recipientId) ?: return
        userRepository.raiseLastSeenReactionId(recipientId, lastReactionId)
    }

    @Transactional
    fun markRead(recipientId: Long, reactionId: Long) {
        val updated = reactionRepository.markRead(reactionId, recipientId, clock.instant())
        if (updated > 0) return
        // 이미 읽은 것은 그대로 성공으로 두고, 남이 받은 것은 없는 것과 같은 응답으로 있는지조차 알리지 않습니다.
        if (!reactionRepository.existsByIdAndRecipientIdAndCanceledFalseAndPostDeletedAtIsNull(reactionId, recipientId)) {
            throw ApiException(ErrorCode.REACTION_NOT_FOUND)
        }
    }

    companion object {
        private const val MAX_UNSEEN_COUNT = 99
    }
}
