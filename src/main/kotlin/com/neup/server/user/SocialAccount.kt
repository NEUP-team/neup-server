package com.neup.server.user

data class SocialAccount(
    val provider: AuthProvider,
    val providerUserId: String
)
