package com.neup.server.user

import com.neup.server.post.PostHook

data class UserProfileResponse(
    val id: Long,
    val nickname: String,
    val topHooks: List<PostHook>
)
