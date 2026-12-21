package com.neup.server.post

import jakarta.persistence.LockModeType
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface PostRepository : JpaRepository<Post, Long> {

    fun countByAuthorIdAndCreatedAtAfter(authorId: Long, createdAt: Instant): Long

    fun existsByAuthorIdAndDeletedAtIsNull(authorId: Long): Boolean

    @Query("select p from Post p where p.id = :postId and p.deletedAt is null")
    fun findActiveById(postId: Long): Post?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Post p where p.id = :postId and p.deletedAt is null")
    fun findActiveByIdForUpdate(postId: Long): Post?

    @Query(
        """
        select p from Post p
        where p.deletedAt is null
          and (:category is null or p.category = :category)
          and (:hook is null or :hook member of p.hooks)
          and (:cursor is null or p.id < :cursor)
        order by p.id desc
        """
    )
    fun findPage(category: PostCategory?, hook: PostHook?, cursor: Long?, limit: Limit): List<Post>

    @Query(
        """
        select p from Post p
        where p.author.id = :authorId
          and p.deletedAt is null
          and (:cursor is null or p.id < :cursor)
        order by p.id desc
        """
    )
    fun findPageByAuthorId(authorId: Long, cursor: Long?, limit: Limit): List<Post>

    // 두 숫자를 한 쿼리로 읽어 글 수와 합계가 서로 다른 시점의 값이 되지 않게 합니다.
    @Query(
        """
        select new com.neup.server.post.PostStats(count(p), coalesce(sum(p.thanksCount), 0))
        from Post p
        where p.author.id = :authorId
          and p.deletedAt is null
        """
    )
    fun findStatsByAuthorId(authorId: Long): PostStats

    @Query("select p.author.id from Post p where p.id = :postId and p.deletedAt is null")
    fun findAuthorIdById(postId: Long): Long?

    @Query("select p.thanksCount from Post p where p.id = :postId and p.deletedAt is null")
    fun findThanksCountById(postId: Long): Int?

    // 읽고 더해 쓰면 동시 요청에 수가 어긋나므로 DB에서 한 번에 더합니다.
    @Modifying
    @Query("update Post p set p.thanksCount = p.thanksCount + :delta where p.id = :postId")
    fun addThanksCount(postId: Long, delta: Int): Int

    @Modifying
    @Query("update Post p set p.commentCount = p.commentCount + :delta where p.id = :postId")
    fun addCommentCount(postId: Long, delta: Int): Int
}
