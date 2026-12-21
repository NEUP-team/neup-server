package com.neup.server.post

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface PostRepository : JpaRepository<Post, Long> {

    fun countByAuthorIdAndCreatedAtAfter(authorId: Long, createdAt: Instant): Long

    @Query(
        """
        select p from Post p
        where (:category is null or p.category = :category)
          and (:hook is null or :hook member of p.hooks)
          and (:cursor is null or p.id < :cursor)
        order by p.id desc
        """
    )
    fun findPage(category: PostCategory?, hook: PostHook?, cursor: Long?, limit: Limit): List<Post>
}
