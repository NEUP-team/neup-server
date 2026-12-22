package com.neup.server.user

import com.neup.server.post.PostHook
import com.neup.server.post.PostStats

data class UserStatsResponse(
    val postCount: Long,
    val thanksCount: Long,
    val bookmarkCount: Long,
    val topHooks: List<PostHook>
) {
    companion object {
        fun from(stats: PostStats, bookmarkCount: Long, topHooks: List<PostHook>): UserStatsResponse =
            UserStatsResponse(stats.postCount, stats.thanksCount, bookmarkCount, topHooks)
    }
}
