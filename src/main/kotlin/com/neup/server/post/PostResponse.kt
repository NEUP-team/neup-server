package com.neup.server.post

import java.time.Instant

data class PostResponse(
    val id: Long,
    val author: PostAuthorResponse,
    val subjectName: String,
    val category: PostCategory,
    val reason: String,
    val hooks: List<PostHook>,
    val thanksCount: Int,
    val isHidden: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(post: Post): PostResponse =
            PostResponse(
                id = post.id,
                author = PostAuthorResponse.from(post.author),
                subjectName = post.subjectName,
                category = post.category,
                reason = post.reason,
                hooks = post.hooks.sorted(),
                thanksCount = post.thanksCount,
                isHidden = post.hiddenAt != null,
                createdAt = post.createdAt
            )
    }
}
