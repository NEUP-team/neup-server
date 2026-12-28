package com.neup.server.post

import java.time.Instant

data class PostResponse(
    val id: Long,
    val author: PostAuthorResponse,
    val subjectName: String,
    val category: PostCategory,
    val reason: String,
    val hooks: List<PostHook>,
    val firstGuide: PostGuideResponse?,
    val thanksCount: Int,
    val isThanked: Boolean,
    val isBookmarked: Boolean,
    val commentCount: Int,
    val isHidden: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(post: Post, isThanked: Boolean, isBookmarked: Boolean): PostResponse =
            PostResponse(
                id = post.id,
                author = PostAuthorResponse.from(post.author),
                subjectName = post.subjectName,
                category = post.category,
                reason = post.reason,
                hooks = post.hooks.sorted(),
                firstGuide = post.guides.firstOrNull()?.let { guide -> PostGuideResponse.from(1, guide) },
                thanksCount = post.thanksCount,
                isThanked = isThanked,
                isBookmarked = isBookmarked,
                commentCount = post.commentCount,
                isHidden = post.hiddenAt != null,
                createdAt = post.createdAt
            )
    }
}
