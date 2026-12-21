package com.neup.server.post

import java.time.Instant

data class PostDetailResponse(
    val id: Long,
    val author: PostAuthorResponse,
    val subjectName: String,
    val category: PostCategory,
    val reason: String,
    val hooks: List<PostHook>,
    val starters: List<PostStarterResponse>,
    val nextStep: String?,
    val thanksCount: Int,
    val isThanked: Boolean,
    val isBookmarked: Boolean,
    val isMine: Boolean,
    val commentCount: Int,
    val createdAt: Instant
) {
    companion object {
        fun from(post: Post, viewerId: Long?, isThanked: Boolean, isBookmarked: Boolean): PostDetailResponse {
            val starters = post.starters.mapIndexed { index, starter ->
                val order = index + 1
                PostStarterResponse.from(order, starter)
            }
            return PostDetailResponse(
                id = post.id,
                author = PostAuthorResponse.from(post.author),
                subjectName = post.subjectName,
                category = post.category,
                reason = post.reason,
                hooks = post.hooks.sorted(),
                starters = starters,
                nextStep = post.nextStep,
                thanksCount = post.thanksCount,
                isThanked = isThanked,
                isBookmarked = isBookmarked,
                isMine = post.author.id == viewerId,
                commentCount = post.commentCount,
                createdAt = post.createdAt
            )
        }
    }
}

data class PostStarterResponse(
    val order: Int,
    val kind: PostStarterKind,
    val title: String,
    val url: String
) {
    companion object {
        fun from(order: Int, starter: PostStarter): PostStarterResponse =
            PostStarterResponse(order, starter.kind, starter.title, starter.url)
    }
}
