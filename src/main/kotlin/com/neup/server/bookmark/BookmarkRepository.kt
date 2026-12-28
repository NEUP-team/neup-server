package com.neup.server.bookmark

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface BookmarkRepository : JpaRepository<Bookmark, Long> {

    fun existsByPostIdAndUserId(postId: Long, userId: Long): Boolean

    @Query("select b.post.id from Bookmark b where b.userId = :userId and b.post.id in :postIds")
    fun findPostIdsByUserIdAndPostIdIn(userId: Long, postIds: Collection<Long>): List<Long>

    @Query(
        """
        select count(b) from Bookmark b
        where b.userId = :userId
          and b.post.deletedAt is null and b.post.hiddenAt is null and b.post.author.withdrawnAt is null
        """
    )
    fun countByUserId(userId: Long): Long

    @Query(
        """
        select b from Bookmark b
        join fetch b.post p
        join fetch p.author a
        where b.userId = :userId
          and p.deletedAt is null and p.hiddenAt is null and a.withdrawnAt is null
          and (:cursor is null or b.id < :cursor)
        order by b.id desc
        """
    )
    fun findPageByUserId(userId: Long, cursor: Long?, limit: Limit): List<Bookmark>

    // 같은 사람이 동시에 여러 번 담아도 한 줄만 남도록 고유 키 충돌을 DB가 걸러 냅니다.
    @Modifying
    @Query(
        value = """
        insert into post_bookmarks (post_id, user_id, created_at)
        values (:postId, :userId, :createdAt)
        on conflict (user_id, post_id) do nothing
        """,
        nativeQuery = true
    )
    fun insertIfAbsent(postId: Long, userId: Long, createdAt: Instant): Int

    @Modifying
    @Query("delete from Bookmark b where b.post.id = :postId and b.userId = :userId")
    fun deleteByPostIdAndUserId(postId: Long, userId: Long): Int
}
