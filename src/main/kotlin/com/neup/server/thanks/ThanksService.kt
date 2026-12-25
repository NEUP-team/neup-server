package com.neup.server.thanks

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.post.PostRepository
import com.neup.server.reaction.ReactionService
import com.neup.server.user.User
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
@EnableConfigurationProperties(ThanksProperties::class)
class ThanksService(
    private val thanksRepository: ThanksRepository,
    private val postRepository: PostRepository,
    private val userRepository: UserRepository,
    private val reactionService: ReactionService,
    private val rateLimiter: RateLimiter,
    private val properties: ThanksProperties,
    private val clock: Clock
) {

    @Transactional
    fun send(userId: Long, postId: Long): ThanksResponse {
        checkRateLimit(userId)
        val user = lockUser(userId)
        if (user.nickname == null) throw ApiException(ErrorCode.NICKNAME_REQUIRED)
        val authorId = findOthersPostAuthorId(userId, postId)
        val inserted = thanksRepository.insertIfAbsent(postId, userId, clock.instant())
        if (inserted > 0) {
            postRepository.addThanksCount(postId, 1)
            reactionService.recordThanks(authorId, userId, postId)
        }
        return currentState(postId, true)
    }

    @Transactional
    fun cancel(userId: Long, postId: Long): ThanksResponse {
        checkRateLimit(userId)
        lockUser(userId)
        findOthersPostAuthorId(userId, postId)
        val deleted = thanksRepository.deleteByPostIdAndUserId(postId, userId)
        if (deleted > 0) {
            postRepository.addThanksCount(postId, -1)
            reactionService.cancelThanks(userId, postId)
        }
        return currentState(postId, false)
    }

    // 보내기·취소를 번갈아 눌러 받은 사람에게 알림이 쏟아지지 않게 사용자 단위로 더 엄격히 막습니다.
    private fun checkRateLimit(userId: Long) {
        if (!rateLimiter.tryAcquire("THANKS:$userId", properties.maxChangesPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    // 탈퇴하면서 수를 빼는 동안 새로 보내거나 취소해 수가 어긋나지 않게 사용자 줄을 잠급니다.
    private fun lockUser(userId: Long): User =
        userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)

    private fun findOthersPostAuthorId(userId: Long, postId: Long): Long {
        val authorId = postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        if (authorId == userId) throw ApiException(ErrorCode.CANNOT_THANK_OWN_POST)
        return authorId
    }

    private fun currentState(postId: Long, isThanked: Boolean): ThanksResponse {
        val thanksCount = postRepository.findThanksCountById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        return ThanksResponse(thanksCount, isThanked)
    }
}
