package com.neup.server.user

import com.neup.server.post.PostStats

data class UserStatsResponse(
    val postCount: Long,
    val thanksCount: Long,
    val bookmarkCount: Long
) {
    companion object {
        fun from(stats: PostStats, bookmarkCount: Long): UserStatsResponse =
            UserStatsResponse(stats.postCount, stats.thanksCount, bookmarkCount)
    }
}
