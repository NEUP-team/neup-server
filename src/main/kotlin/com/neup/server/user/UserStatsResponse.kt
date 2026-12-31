package com.neup.server.user

import com.neup.server.post.PostHook
import com.neup.server.post.PostStats

data class UserStatsResponse(
    val postCount: Long,
    val thanksCount: Long,
    val bookmarkCount: Long,
    val thankedPostCount: Long,
    val commentCount: Long,
    val topHooks: List<PostHook>
) {
    companion object {
        fun from(
            stats: PostStats,
            bookmarkCount: Long,
            thankedPostCount: Long,
            commentCount: Long,
            topHooks: List<PostHook>
        ): UserStatsResponse =
            UserStatsResponse(
                postCount = stats.postCount,
                thanksCount = stats.thanksCount,
                bookmarkCount = bookmarkCount,
                thankedPostCount = thankedPostCount,
                commentCount = commentCount,
                topHooks = topHooks
            )
    }
}
