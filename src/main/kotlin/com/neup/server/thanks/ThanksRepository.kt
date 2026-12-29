package com.neup.server.thanks

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ThanksRepository : JpaRepository<Thanks, ThanksId> {

    // 같은 사람이 동시에 여러 번 보내도 한 줄만 남도록 기본 키 충돌을 DB가 걸러 냅니다.
    @Modifying
    @Query(
        value = """
        insert into post_thanks (post_id, user_id, created_at)
        values (:postId, :userId, :createdAt)
        on conflict do nothing
        """,
        nativeQuery = true
    )
    fun insertIfAbsent(postId: Long, userId: Long, createdAt: Instant): Int

    @Query("select t.id.userId from Thanks t where t.id.postId = :postId and t.id.userId in :userIds")
    fun findUserIdsByPostIdAndUserIdIn(postId: Long, userIds: Collection<Long>): List<Long>

    @Query("select t.id.postId from Thanks t where t.id.userId = :userId and t.id.postId in :postIds")
    fun findPostIdsByUserIdAndPostIdIn(userId: Long, postIds: Collection<Long>): List<Long>

    @Query(
        """
        select count(t) from Thanks t
        join Post p on p.id = t.id.postId
        where t.id.userId = :userId
          and p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
        """
    )
    fun countByUserId(userId: Long): Long

    @Query(
        """
        select t from Thanks t
        join Post p on p.id = t.id.postId
        where t.id.userId = :userId
          and p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
          and t.createdAt <= :cursorCreatedAt
          and (t.createdAt < :cursorCreatedAt or t.id.postId < :cursorPostId)
        order by t.createdAt desc, t.id.postId desc
        """
    )
    fun findPageByUserId(userId: Long, cursorCreatedAt: Instant, cursorPostId: Long, limit: Limit): List<Thanks>

    @Modifying
    @Query("delete from Thanks t where t.id.postId = :postId and t.id.userId = :userId")
    fun deleteByPostIdAndUserId(postId: Long, userId: Long): Int
}
