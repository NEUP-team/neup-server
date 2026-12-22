package com.neup.server.post

data class PostHookCount(
    val hook: PostHook,
    val postCount: Long,
    val latestPostId: Long
)
