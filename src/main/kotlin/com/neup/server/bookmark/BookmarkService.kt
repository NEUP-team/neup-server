package com.neup.server.bookmark

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.post.PostRepository
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
@EnableConfigurationProperties(BookmarkProperties::class)
class BookmarkService(
    private val bookmarkRepository: BookmarkRepository,
    private val postRepository: PostRepository,
    private val userRepository: UserRepository,
    private val rateLimiter: RateLimiter,
    private val properties: BookmarkProperties,
    private val clock: Clock
) {

    @Transactional
    fun add(userId: Long, postId: Long): BookmarkResponse {
        checkRateLimit(userId)
        checkUserExists(userId)
        checkOthersPost(userId, postId)
        bookmarkRepository.insertIfAbsent(postId, userId, clock.instant())
        return BookmarkResponse(true)
    }

    @Transactional
    fun remove(userId: Long, postId: Long): BookmarkResponse {
        checkRateLimit(userId)
        checkUserExists(userId)
        checkOthersPost(userId, postId)
        bookmarkRepository.deleteByPostIdAndUserId(postId, userId)
        return BookmarkResponse(false)
    }

    private fun checkRateLimit(userId: Long) {
        if (!rateLimiter.tryAcquire("BOOKMARK:$userId", properties.maxChangesPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    // 토큰은 맞지만 사용자가 없으면(지워진 계정) 로그인부터 다시 하게 합니다.
    private fun checkUserExists(userId: Long) {
        if (!userRepository.existsById(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
    }

    private fun checkOthersPost(userId: Long, postId: Long) {
        val authorId = postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        if (authorId == userId) throw ApiException(ErrorCode.CANNOT_BOOKMARK_OWN_POST)
    }
}
