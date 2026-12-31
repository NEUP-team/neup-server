package com.neup.server.moderation

import java.time.Clock
import java.time.Instant

// 짧은 토큰을 끝나기 조금 전까지 다시 쓰게 기억합니다.
class AccessTokenCache(private val clock: Clock) {

    @Volatile
    private var accessToken: AccessToken? = null

    fun find(request: () -> TokenResponse?): String? {
        val now = clock.instant()
        accessToken?.let { if (now.isBefore(it.refreshAt)) return it.value }
        val response = request() ?: return null
        val refreshAt = now.plusSeconds(response.expiresInSeconds - TOKEN_MARGIN_SECONDS)
        accessToken = AccessToken(response.value, refreshAt)
        return response.value
    }

    fun clear() {
        accessToken = null
    }

    private data class AccessToken(val value: String, val refreshAt: Instant)

    companion object {
        private const val TOKEN_MARGIN_SECONDS = 60L
    }
}
