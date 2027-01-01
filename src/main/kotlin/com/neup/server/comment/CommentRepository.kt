package com.neup.server.comment

import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.jpa.repository.QueryHints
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

    // 위 목록에 나오는 댓글만 줍니다.
    @Query(
        """
        select c from Comment c
        join fetch c.author
        where c.id = :commentId and c.postId = :postId
          and c.hiddenAt is null and c.author.withdrawnAt is null
        """
    )
    fun findVisible(commentId: Long, postId: Long): Comment?

    // 쓴 사람이 열 수 있는 글의 댓글만 줍니다. 빠지는 댓글이 아주 많은 사람을 조회해도 DB를 오래 붙잡지 못하게 시간을 제한합니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        """
        select new com.neup.server.comment.CommentWithPost(c, p) from Comment c
        join Post p on p.id = c.postId
        join p.author a
        where c.author.id = :authorId
          and p.deletedAt is null and a.withdrawnAt is null
          and (p.hiddenAt is null or a.id = :authorId)
          and (:cursor is null or c.id < :cursor)
        order by c.id desc
        """
    )
    fun findPageWithHiddenByAuthorId(authorId: Long, cursor: Long?, limit: Limit): List<CommentWithPost>

    // 위 목록에 나오는 댓글만 셉니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        """
        select count(c) from Comment c
        join Post p on p.id = c.postId
        join p.author a
        where c.author.id = :authorId
          and p.deletedAt is null and a.withdrawnAt is null
          and (p.hiddenAt is null or a.id = :authorId)
        """
    )
    fun countWithHiddenByAuthorId(authorId: Long): Long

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

    @Modifying
    @Query(
        """
        delete from Comment c
        where c.id = :commentId
          and c.hiddenAt is null
          and exists (select 1 from User u where u.id = c.author.id and u.withdrawnAt is null)
        """
    )
    fun deleteVisibleById(commentId: Long): Int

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
