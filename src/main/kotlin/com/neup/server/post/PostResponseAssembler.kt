package com.neup.server.post

import com.neup.server.bookmark.BookmarkRepository
import com.neup.server.thanks.ThanksRepository
import org.springframework.stereotype.Component

@Component
class PostResponseAssembler(
    private val thanksRepository: ThanksRepository,
    private val bookmarkRepository: BookmarkRepository
) {

    // 글마다 조회하지 않게 한 페이지의 글을 모아 한 번씩만 조회합니다.
    fun assemble(posts: List<Post>, viewerId: Long?): List<PostResponse> {
        val postIds = posts.map { it.id }
        val thankedPostIds = findIds(postIds, viewerId, thanksRepository::findPostIdsByUserIdAndPostIdIn)
        val bookmarkedPostIds = findIds(postIds, viewerId, bookmarkRepository::findPostIdsByUserIdAndPostIdIn)
        return posts.map { post ->
            PostResponse.from(post, post.id in thankedPostIds, post.id in bookmarkedPostIds)
        }
    }

    private fun findIds(postIds: List<Long>, viewerId: Long?, find: (Long, Collection<Long>) -> List<Long>): Set<Long> =
        if (viewerId == null || postIds.isEmpty()) emptySet() else find(viewerId, postIds).toSet()
}
