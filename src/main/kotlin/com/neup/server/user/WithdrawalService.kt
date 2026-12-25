package com.neup.server.user

import com.neup.server.auth.RefreshTokenRepository
import com.neup.server.comment.CommentRepository
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.post.PostRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
@EnableConfigurationProperties(WithdrawalProperties::class)
class WithdrawalService(
    private val userRepository: UserRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val commentRepository: CommentRepository,
    private val postRepository: PostRepository,
    private val rateLimiter: RateLimiter,
    private val properties: WithdrawalProperties,
    private val clock: Clock
) {

    // 글·댓글·반응은 지우지 않고, 조회할 때 쓴 사람이 탈퇴했는지 보고 뺍니다. 저장해 둔 수만 여기서 맞춥니다.
    @Transactional(timeout = TIMEOUT_SECONDS)
    fun withdraw(userId: Long) {
        if (!rateLimiter.tryAcquire("WITHDRAWAL:$userId", properties.maxWithdrawalsPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
        if (userRepository.withdraw(userId, clock.instant()) == 0) throw ApiException(ErrorCode.UNAUTHORIZED)
        changeReactedCounts(userId, -1)
        refreshTokenRepository.deleteAllByUserId(userId)
    }

    // 남겨 둔 글·댓글·반응이 다시 조회되고, 탈퇴할 때 뺀 수도 함께 돌아옵니다.
    @Transactional(timeout = TIMEOUT_SECONDS)
    fun restore(userId: Long) {
        if (userRepository.restore(userId) == 0) return
        changeReactedCounts(userId, 1)
    }

    // 잠그는 순서(사용자, 댓글, 글)는 댓글 쓰기·신고 숨김과 같아야 서로 기다리다 멈추지 않습니다.
    private fun changeReactedCounts(userId: Long, sign: Int) {
        commentRepository.lockAllByAuthorId(userId)
        postRepository.lockAllReactedByUserId(userId)
        postRepository.addCountsReactedByUserId(userId, sign)
    }

    companion object {
        private const val TIMEOUT_SECONDS = 10
    }
}
