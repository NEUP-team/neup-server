package com.neup.server.comment

import jakarta.persistence.LockModeType
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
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
          and c.hiddenAt is null and c.author.withdrawnAt is null
          and (:cursor is null or c.id > :cursor)
        order by c.id asc
        """
    )
    fun findPage(postId: Long, cursor: Long?, limit: Limit): List<Comment>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        select c from Comment c
        where c.id = :commentId and c.postId = :postId
          and c.hiddenAt is null
          and exists (select 1 from User u where u.id = c.author.id and u.withdrawnAt is null)
        """
    )
    fun findVisibleForUpdate(commentId: Long, postId: Long): Comment?

    @Query(
        """
        select c.author.id from Comment c
        where c.id = :commentId and c.postId = :postId
          and c.hiddenAt is null and c.author.withdrawnAt is null
        """
    )
    fun findAuthorIdByIdAndPostId(commentId: Long, postId: Long): Long?

    @Modifying
    @Query("delete from Comment c where c.id = :commentId and c.author.id = :authorId and c.hiddenAt is null")
    fun deleteByIdAndAuthorId(commentId: Long, authorId: Long): Int

    // 신고로 숨기는 중인 댓글을 탈퇴에서도 세어 댓글 수를 두 번 빼지 않게, 세기 전에 먼저 잠급니다.
    @Query(
        value = """
        select count(*) from (
            select 1 from post_comments where author_id = :authorId order by id for no key update
        ) locked
        """,
        nativeQuery = true
    )
    fun lockAllByAuthorId(authorId: Long): Long
}
