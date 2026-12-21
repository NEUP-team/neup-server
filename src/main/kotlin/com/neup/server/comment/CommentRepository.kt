package com.neup.server.comment

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface CommentRepository : JpaRepository<Comment, Long> {

    fun countByAuthorIdAndCreatedAtAfter(authorId: Long, createdAt: Instant): Long

    @Query(
        """
        select c from Comment c
        join fetch c.author
        where c.postId = :postId
          and (:cursor is null or c.id > :cursor)
        order by c.id asc
        """
    )
    fun findPage(postId: Long, cursor: Long?, limit: Limit): List<Comment>
}
