package com.neup.server.auth

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("neup.auth")
data class AuthProperties(
    val frontUrl: String,
    val tokenSecret: String,
    val accessTokenValidity: Duration,
    val refreshTokenValidity: Duration,
    val maxRefreshTokensPerUser: Int,
    val maxUsedRefreshTokensPerUser: Int,
    val cookieSecure: Boolean,
    val externalConnectTimeout: Duration,
    val externalReadTimeout: Duration
) {
    init {
        // HS256 서명 키는 256비트보다 짧으면 쉽게 맞힐 수 있어 시작할 때 막습니다.
        require(tokenSecret.toByteArray().size >= MIN_TOKEN_SECRET_BYTES) {
            "neup.auth.token-secret은 ${MIN_TOKEN_SECRET_BYTES}바이트 이상이어야 합니다."
        }
    }

    companion object {
        private const val MIN_TOKEN_SECRET_BYTES = 32
    }
}
