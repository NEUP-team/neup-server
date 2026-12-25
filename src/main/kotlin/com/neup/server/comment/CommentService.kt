package com.neup.server.comment

import com.neup.server.common.ApiException
import com.neup.server.common.CursorParser
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.post.PostRepository
import com.neup.server.reaction.ReactionService
import com.neup.server.thanks.ThanksId
import com.neup.server.thanks.ThanksRepository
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
    private val rateLimiter: RateLimiter,
    private val properties: CommentProperties,
    private val clock: Clock
) {

    @Transactional
    fun create(userId: Long, postId: Long, request: CreateCommentRequest): CommentResponse {
        checkRateLimit(userId)
        // 같은 사람이 동시에 여러 번 보내도 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
        val author = userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (author.nickname == null) throw ApiException(ErrorCode.NICKNAME_REQUIRED)
        val postAuthorId = postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val now = clock.instant()
        val since = now.minus(COMMENT_LIMIT_WINDOW)
        if (commentRepository.countByAuthorIdAndCreatedAtAfter(userId, since) >= properties.maxCommentsPerHour) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
        val comment = Comment(
            postId = postId,
            author = author,
            content = request.content.trim(),
            createdAt = now
        )
        val savedComment = commentRepository.save(comment)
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

    @Transactional
    fun delete(userId: Long, postId: Long, commentId: Long) {
        checkRateLimit(userId)
        // 탈퇴하면서 댓글 수를 빼는 동안 지워 두 번 빼지 않게 사용자 줄을 잠급니다.
        userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val authorId = commentRepository.findAuthorIdByIdAndPostId(commentId, postId)
            ?: throw ApiException(ErrorCode.COMMENT_NOT_FOUND)
        if (authorId != userId) throw ApiException(ErrorCode.FORBIDDEN)
        // 같은 댓글을 동시에 여러 번 지워도 수는 한 번만 빼도록 실제로 지운 줄 수를 봅니다.
        val deleted = commentRepository.deleteByIdAndAuthorId(commentId, userId)
        if (deleted == 0) throw ApiException(ErrorCode.COMMENT_NOT_FOUND)
        postRepository.addCommentCount(postId, -1)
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
