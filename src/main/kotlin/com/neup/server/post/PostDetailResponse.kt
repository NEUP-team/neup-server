package com.neup.server.post

import java.time.Instant

data class PostDetailResponse(
    val id: Long,
    val author: PostAuthorResponse,
    val subjectName: String,
    val category: PostCategory,
    val reason: String,
    val hooks: List<PostHook>,
    val guides: List<PostGuideResponse>,
    val nextStep: String?,
    val thanksCount: Int,
    val isThanked: Boolean,
    val isBookmarked: Boolean,
    val isMine: Boolean,
    val commentCount: Int,
    val isHidden: Boolean,
    val isUnderReview: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(
            post: Post,
            viewerId: Long?,
            isThanked: Boolean,
            isBookmarked: Boolean,
            isUnderReview: Boolean
        ): PostDetailResponse {
            val guides = post.guides.mapIndexed { index, guide ->
                val order = index + 1
                PostGuideResponse.from(order, guide)
            }
            return PostDetailResponse(
                id = post.id,
                author = PostAuthorResponse.from(post.author),
                subjectName = post.subjectName,
                category = post.category,
                reason = post.reason,
                hooks = post.hooks.sorted(),
                guides = guides,
                nextStep = post.nextStep,
                thanksCount = post.thanksCount,
                isThanked = isThanked,
                isBookmarked = isBookmarked,
                isMine = post.author.id == viewerId,
                commentCount = post.commentCount,
                isHidden = post.hiddenAt != null,
                isUnderReview = isUnderReview,
                createdAt = post.createdAt
            )
        }
    }
}

data class PostGuideResponse(
    val order: Int,
    val kind: PostGuideKind,
    val title: String,
    val url: String
) {
    companion object {
        fun from(order: Int, guide: PostGuide): PostGuideResponse =
            PostGuideResponse(order, guide.kind, guide.title, guide.url)

        // 목록을 보기만 해도 보는 사람의 IP가 다른 사이트에 알려지거나 올린 뒤 바꿔치기한 사진이 뜨지 않게, 사진은 고르지 않습니다.
        fun firstYoutubeVideo(guides: List<PostGuide>): PostGuideResponse? {
            val index = guides.indexOfFirst { guide -> guide.isYoutubeVideo() }
            if (index == -1) return null
            val order = index + 1
            return from(order, guides[index])
        }
    }
}
