package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.sanction.SanctionService
import com.neup.server.user.UserRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Service
class AuthService(
    private val refreshTokenRepository: RefreshTokenRepository,
    private val userRepository: UserRepository,
    private val sanctionService: SanctionService,
    private val accessTokenProvider: AccessTokenProvider,
    private val properties: AuthProperties,
    private val clock: Clock
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun issueRefreshToken(userId: Long): String {
        val token = TokenHasher.newToken()
        val now = clock.instant()
        val expiresAt = now.plus(properties.refreshTokenValidity)
        refreshTokenRepository.save(RefreshToken(userId, TokenHasher.hash(token), expiresAt, now))
        removeOldestOverLimit(userId)
        removeOldestUsedOverLimit(userId, now)
        return token
    }

    // 리프레시 토큰은 한 번만 쓸 수 있고, 쓸 때마다 새 토큰으로 바꿉니다.
    @Transactional(noRollbackFor = [ApiException::class])
    fun refresh(rawToken: String): RefreshResult {
        val stored = refreshTokenRepository.findByTokenHash(TokenHasher.hash(rawToken))
            ?: throw ApiException(ErrorCode.INVALID_REFRESH_TOKEN)
        val now = clock.instant()
        val usedAt = stored.usedAt
        if (usedAt != null) {
            // 여러 탭이 거의 동시에 재발급하는 경우는 막기만 하고, 그보다 늦게 다시 쓰이면 탈취로 보고 그 사람의 로그인을 모두 끊습니다.
            if (!usedAt.plus(REUSE_GRACE_PERIOD).isBefore(now)) throw ConcurrentRefreshException()
            log.warn("이미 쓴 리프레시 토큰이 다시 쓰여 사용자 {}의 로그인을 모두 끊음", stored.userId)
            refreshTokenRepository.deleteAllByUserId(stored.userId)
            throw ApiException(ErrorCode.INVALID_REFRESH_TOKEN)
        }
        if (!stored.expiresAt.isAfter(now)) {
            refreshTokenRepository.delete(stored)
            throw ApiException(ErrorCode.INVALID_REFRESH_TOKEN)
        }
        // 탈퇴와 재발급이 겹쳐 지우지 못하고 남은 토큰이나 이용이 정지된 사람의 토큰으로 로그인이 이어지지 않게 합니다.
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(stored.userId) || sanctionService.isBanned(stored.userId)) {
            refreshTokenRepository.deleteAllByUserId(stored.userId)
            throw ApiException(ErrorCode.INVALID_REFRESH_TOKEN)
        }
        stored.markUsed(now)
        val newRefreshToken = issueRefreshToken(stored.userId)
        return RefreshResult(accessTokenProvider.issue(stored.userId), newRefreshToken)
    }

    @Transactional
    fun logout(rawToken: String) {
        val stored = refreshTokenRepository.findByTokenHash(TokenHasher.hash(rawToken)) ?: return
        refreshTokenRepository.delete(stored)
    }

    // 쓴 토큰도 만료될 때까지 남겨야, 훔친 토큰이 먼저 쓰이고 주인이 며칠 뒤에 돌아와도 탈취를 알아챌 수 있습니다.
    @Transactional(timeout = CLEANUP_TIMEOUT_SECONDS)
    fun deleteExpiredRefreshTokens(): Int =
        refreshTokenRepository.deleteExpired(clock.instant(), MAX_DELETED_TOKENS_PER_CLEANUP)

    // 한 사람이 쌓을 수 있는 로그인 수를 묶어, 토큰을 무한히 만들어 DB를 채우는 일을 막습니다.
    private fun removeOldestOverLimit(userId: Long) {
        val activeTokens = refreshTokenRepository.findAllByUserIdAndUsedAtIsNullOrderByCreatedAtDesc(userId)
        val overLimit = activeTokens.drop(properties.maxRefreshTokensPerUser)
        if (overLimit.isNotEmpty()) refreshTokenRepository.deleteAll(overLimit)
    }

    // 재발급을 되풀이해 쓴 토큰으로 DB를 채우는 일을 막되, 탈취 기록을 바로 밀어내지 못하게 하루 안에 쓴 것은 지우지 않습니다.
    private fun removeOldestUsedOverLimit(userId: Long, now: Instant) {
        val usedBefore = now.minus(MIN_USED_TOKEN_RETENTION)
        refreshTokenRepository.deleteOldestUsed(userId, usedBefore, properties.maxUsedRefreshTokensPerUser)
    }

    companion object {
        private val REUSE_GRACE_PERIOD: Duration = Duration.ofSeconds(10)
        private val MIN_USED_TOKEN_RETENTION: Duration = Duration.ofDays(1)
        private const val CLEANUP_TIMEOUT_SECONDS = 5
        private const val MAX_DELETED_TOKENS_PER_CLEANUP = 10_000
    }
}

data class RefreshResult(
    val accessToken: AccessToken,
    val refreshToken: String
)
