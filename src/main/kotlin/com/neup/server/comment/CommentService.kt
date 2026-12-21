package com.neup.server.comment

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.post.PostRepository
import com.neup.server.thanks.ThanksId
import com.neup.server.thanks.ThanksRepository
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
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
    private val rateLimiter: RateLimiter,
    private val properties: CommentProperties,
    private val clock: Clock
) {

    @Transactional
    fun create(userId: Long, postId: Long, request: CreateCommentRequest): CommentResponse {
        checkRateLimit(userId)
        // 같은 사람이 동시에 여러 번 보내도 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
        val author = userRepository.findByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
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
        val hasSentThanks = thanksRepository.existsById(ThanksId(postId, userId))
        return CommentResponse.from(savedComment, postAuthorId, hasSentThanks, userId)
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
