package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

@Service
class AuthService(
    private val refreshTokenRepository: RefreshTokenRepository,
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
        stored.markUsed(now)
        val newRefreshToken = issueRefreshToken(stored.userId)
        return RefreshResult(accessTokenProvider.issue(stored.userId), newRefreshToken)
    }

    @Transactional
    fun logout(rawToken: String) {
        val stored = refreshTokenRepository.findByTokenHash(TokenHasher.hash(rawToken)) ?: return
        refreshTokenRepository.delete(stored)
    }

    @Transactional
    fun deleteStaleRefreshTokens(): Int {
        val now = clock.instant()
        return refreshTokenRepository.deleteStale(now, now.minus(USED_TOKEN_RETENTION))
    }

    // 한 사람이 쌓을 수 있는 로그인 수를 묶어, 토큰을 무한히 만들어 DB를 채우는 일을 막습니다.
    private fun removeOldestOverLimit(userId: Long) {
        val activeTokens = refreshTokenRepository.findAllByUserIdAndUsedAtIsNullOrderByCreatedAtDesc(userId)
        val overLimit = activeTokens.drop(properties.maxRefreshTokensPerUser)
        if (overLimit.isNotEmpty()) refreshTokenRepository.deleteAll(overLimit)
    }

    companion object {
        private val REUSE_GRACE_PERIOD: Duration = Duration.ofSeconds(10)
        private val USED_TOKEN_RETENTION: Duration = Duration.ofDays(1)
    }
}

data class RefreshResult(
    val accessToken: AccessToken,
    val refreshToken: String
)
