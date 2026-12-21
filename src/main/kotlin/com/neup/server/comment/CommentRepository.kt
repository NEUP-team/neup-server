package com.neup.server.comment

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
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

    fun findByIdAndPostId(commentId: Long, postId: Long): Comment?

    @Query("select c.author.id from Comment c where c.id = :commentId and c.postId = :postId")
    fun findAuthorIdByIdAndPostId(commentId: Long, postId: Long): Long?

    @Modifying
    @Query("delete from Comment c where c.id = :commentId and c.author.id = :authorId")
    fun deleteByIdAndAuthorId(commentId: Long, authorId: Long): Int
}
