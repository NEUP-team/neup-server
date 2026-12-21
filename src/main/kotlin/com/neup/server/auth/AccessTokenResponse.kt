package com.neup.server.auth

import java.time.Instant

data class AccessTokenResponse(
    val accessToken: String,
    val expiresAt: Instant
) {
    companion object {
        fun from(accessToken: AccessToken): AccessTokenResponse = AccessTokenResponse(accessToken.value, accessToken.expiresAt)
    }
}
