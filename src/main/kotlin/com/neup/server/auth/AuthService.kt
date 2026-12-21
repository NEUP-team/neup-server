package com.neup.server.auth

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class AuthService(
    private val refreshTokenRepository: RefreshTokenRepository,
    private val properties: AuthProperties,
    private val clock: Clock
) {

    @Transactional
    fun issueRefreshToken(userId: Long): String {
        val token = TokenHasher.newToken()
        val now = clock.instant()
        val expiresAt = now.plus(properties.refreshTokenValidity)
        refreshTokenRepository.save(RefreshToken(userId, TokenHasher.hash(token), expiresAt, now))
        removeOldestOverLimit(userId)
        return token
    }

    // 한 사람이 쌓을 수 있는 로그인 수를 묶어, 토큰을 무한히 만들어 DB를 채우는 일을 막습니다.
    private fun removeOldestOverLimit(userId: Long) {
        val tokens = refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
        val overLimit = tokens.drop(properties.maxRefreshTokensPerUser)
        if (overLimit.isNotEmpty()) refreshTokenRepository.deleteAll(overLimit)
    }
}
