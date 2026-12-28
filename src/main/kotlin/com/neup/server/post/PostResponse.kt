package com.neup.server.post

import java.time.Instant

data class PostResponse(
    val id: Long,
    val author: PostAuthorResponse,
    val subjectName: String,
    val category: PostCategory,
    val reason: String,
    val hooks: List<PostHook>,
    val videoUrl: String?,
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
                videoUrl = videoUrlOf(post.guides),
                thanksCount = post.thanksCount,
                isThanked = isThanked,
                isBookmarked = isBookmarked,
                commentCount = post.commentCount,
                isHidden = post.hiddenAt != null,
                createdAt = post.createdAt
            )

        // 사진과 링크 주소는 열기만 해도 보는 사람의 IP가 그 주소의 주인에게 알려져 목록에 넣지 않습니다.
        private fun videoUrlOf(guides: List<PostGuide>): String? =
            guides.filter { it.kind == PostGuideKind.VIDEO }.firstNotNullOfOrNull { YoutubeUrl.toWatchUrl(it.url) }
    }
}
