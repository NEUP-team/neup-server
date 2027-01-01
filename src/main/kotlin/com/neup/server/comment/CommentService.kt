package com.neup.server.comment

import com.neup.server.common.ApiException
import com.neup.server.common.CursorParser
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.moderation.CheckTarget
import com.neup.server.moderation.CheckedContent
import com.neup.server.moderation.ContentCheckStore
import com.neup.server.post.CommentTarget
import com.neup.server.post.PostRepository
import com.neup.server.reaction.ReactionService
import com.neup.server.sanction.SanctionService
import com.neup.server.thanks.ThanksId
import com.neup.server.thanks.ThanksRepository
import com.neup.server.user.User
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

@Service
@EnableConfigurationProperties(CommentProperties::class)
class CommentService(
    private val commentRepository: CommentRepository,
    private val postRepository: PostRepository,
    private val userRepository: UserRepository,
    private val thanksRepository: ThanksRepository,
    private val reactionService: ReactionService,
    private val contentCheckStore: ContentCheckStore,
    private val sanctionService: SanctionService,
    private val rateLimiter: RateLimiter,
    private val properties: CommentProperties,
    private val clock: Clock
) {

    // 어차피 저장하지 못할 댓글로 검사 한도와 비용을 쓰지 않게 먼저 확인합니다. 저장할 때 잠그고 다시 확인합니다.
    @Transactional(readOnly = true)
    fun checkCanCreate(userId: Long, postId: Long): CommentTarget {
        checkRateLimit(userId)
        val author = userRepository.findByIdAndWithdrawnAtIsNull(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        return checkAuthor(author, postId)
    }

    @Transactional
    fun create(
        userId: Long,
        postId: Long,
        request: CreateCommentRequest,
        checked: CheckedContent
    ): CommentResponse {
        // 같은 사람이 동시에 여러 번 보내도 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
        val author = userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val postAuthorId = checkAuthor(author, postId).authorId
        val comment = Comment(
            postId = postId,
            author = author,
            content = request.content.trim(),
            createdAt = clock.instant()
        )
        val savedComment = commentRepository.save(comment)
        checked.flag?.let { contentCheckStore.saveFlag(CheckTarget.COMMENT, postId, savedComment.id, it) }
        postRepository.addCommentCount(postId, 1)
        reactionService.recordComment(postAuthorId, savedComment)
        val hasSentThanks = thanksRepository.existsById(ThanksId(postId, userId))
        return CommentResponse.from(savedComment, postAuthorId, hasSentThanks, userId)
    }

    @Transactional(readOnly = true)
    fun getPage(postId: Long, viewerId: Long?, cursor: String?, size: Int): CommentListResponse {
        val cursorId = CursorParser.parseId(cursor)
        val post = postRepository.findVisibleById(postId, viewerId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val postAuthorId = post.author.id
        // 한 개를 더 읽어 다음 페이지가 있는지 압니다.
        val fetchSize = size + 1
        val comments = commentRepository.findPage(postId, cursorId, Limit.of(fetchSize))
        val pageComments = comments.take(size)
        val nextCursor = if (comments.size > size) pageComments.last().id.toString() else null
        val authorIds = pageComments.map { comment -> comment.author.id }.toSet()
        val thankedAuthorIds = if (authorIds.isEmpty()) {
            emptySet()
        } else {
            thanksRepository.findUserIdsByPostIdAndUserIdIn(postId, authorIds).toSet()
        }
        val items = pageComments.map { comment ->
            val hasSentThanks = comment.author.id in thankedAuthorIds
            CommentResponse.from(comment, postAuthorId, hasSentThanks, viewerId)
        }
        return CommentListResponse(items, nextCursor)
    }

    @Transactional(readOnly = true)
    fun get(postId: Long, commentId: Long, viewerId: Long?): CommentResponse {
        val post = postRepository.findVisibleById(postId, viewerId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val comment = commentRepository.findVisible(commentId, postId)
            ?: throw ApiException(ErrorCode.COMMENT_NOT_FOUND)
        val hasSentThanks = thanksRepository.existsById(ThanksId(postId, comment.author.id))
        return CommentResponse.from(comment, post.author.id, hasSentThanks, viewerId)
    }

    @Transactional(readOnly = true)
    fun getMyPage(userId: Long, cursor: String?, size: Int): MyCommentListResponse {
        val cursorId = CursorParser.parseId(cursor)
        // 토큰은 맞지만 사용자가 없으면(지워지거나 탈퇴한 계정) 로그인부터 다시 하게 합니다.
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        // 한 개를 더 읽어 다음 페이지가 있는지 압니다.
        val fetchSize = size + 1
        val comments = commentRepository.findPageWithHiddenByAuthorId(userId, cursorId, Limit.of(fetchSize))
        val pageComments = comments.take(size)
        val nextCursor = if (comments.size > size) pageComments.last().comment.id.toString() else null
        return MyCommentListResponse(pageComments.map(MyCommentResponse::from), nextCursor)
    }

    @Transactional
    fun delete(userId: Long, postId: Long, commentId: Long) {
        checkRateLimit(userId)
        // 탈퇴하면서 댓글 수를 빼는 동안 지워 두 번 빼지 않게 사용자 줄을 잠급니다.
        userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val postAuthorId = postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val comment = commentRepository.findVisibleForUpdate(commentId, postId)
            ?: throw ApiException(ErrorCode.COMMENT_NOT_FOUND)
        if (userId != comment.author.id && userId != postAuthorId) throw ApiException(ErrorCode.FORBIDDEN)
        // 잠그기를 기다리는 사이 댓글을 쓴 사람이 탈퇴하면 댓글 수를 이미 뺐으므로, 잠근 뒤 다시 확인하며 지웁니다.
        val deleted = commentRepository.deleteVisibleById(commentId)
        if (deleted == 0) throw ApiException(ErrorCode.COMMENT_NOT_FOUND)
        postRepository.addCommentCount(postId, -1)
    }

    private fun checkAuthor(author: User, postId: Long): CommentTarget {
        if (author.nickname == null) throw ApiException(ErrorCode.NICKNAME_REQUIRED)
        sanctionService.checkCanWrite(author.id)
        val target = postRepository.findCommentTargetById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val since = clock.instant().minus(COMMENT_LIMIT_WINDOW)
        if (commentRepository.countByAuthorIdAndCreatedAtAfter(author.id, since) >= properties.maxCommentsPerHour) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
        return target
    }

    // 쓰기·지우기를 번갈아 보내 글쓴이의 새 소식을 도배하지 못하게 사용자 단위로 더 엄격히 막습니다.
    private fun checkRateLimit(userId: Long) {
        if (!rateLimiter.tryAcquire("COMMENT:$userId", properties.maxChangesPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    companion object {
        private val COMMENT_LIMIT_WINDOW = Duration.ofHours(1)
    }
}
