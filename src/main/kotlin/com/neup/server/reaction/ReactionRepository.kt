package com.neup.server.reaction

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ReactionRepository : JpaRepository<Reaction, Long> {

    // 취소했다가 다시 보내면 새 줄을 만들지 않고 처음 줄을 되살려, 시각·읽음 상태가 그대로 남고 안 본 수도 늘지 않게 합니다.
    @Modifying
    @Query(
        value = """
        insert into reactions (recipient_id, actor_id, post_id, type, canceled, created_at)
        values (:recipientId, :actorId, :postId, 'THANKS', false, :createdAt)
        on conflict (post_id, actor_id) where type = 'THANKS'
        do update set canceled = false
        """,
        nativeQuery = true
    )
    fun upsertThanks(recipientId: Long, actorId: Long, postId: Long, createdAt: Instant): Int

    @Modifying
    @Query(
        """
        update Reaction r set r.canceled = true
        where r.post.id = :postId
          and r.actor.id = :actorId
          and r.type = com.neup.server.reaction.ReactionType.THANKS
        """
    )
    fun cancelThanks(postId: Long, actorId: Long): Int

    @Query(
        """
        select r from Reaction r
        join fetch r.actor a
        join fetch r.post p
        left join fetch r.comment c
        where r.recipientId = :recipientId
          and r.canceled = false
          and a.withdrawnAt is null
          and p.deletedAt is null and p.author.withdrawnAt is null
          and (p.hiddenAt is null or r.type in (
            POST_HIDDEN, POST_RESTORED, WARNED, WRITE_SUSPENDED,
            POST_REPORT_REMOVED, POST_REPORT_KEPT, COMMENT_REPORT_REMOVED, COMMENT_REPORT_KEPT
          ))
          and (c.hiddenAt is null or r.type in (COMMENT_HIDDEN, COMMENT_RESTORED, WARNED, WRITE_SUSPENDED))
          and (:cursor is null or r.id < :cursor)
        order by r.id desc
        """
    )
    fun findPage(recipientId: Long, cursor: Long?, limit: Limit): List<Reaction>

    // 안 본 것이 아무리 많아도 상한까지만 세어, 점 하나를 찍으려고 전체를 세지 않게 합니다.
    @Query(
        value = """
        select count(*) from (
            select 1 from reactions r
            join users a on a.id = r.actor_id
            join posts p on p.id = r.post_id
            join users pa on pa.id = p.author_id
            left join post_comments c on c.id = r.comment_id
            where r.recipient_id = :recipientId
              and r.id > :lastSeenId
              and r.canceled = false
              and a.withdrawn_at is null
              and p.deleted_at is null and pa.withdrawn_at is null
              and (p.hidden_at is null or r.type in (
                'POST_HIDDEN', 'POST_RESTORED', 'WARNED', 'WRITE_SUSPENDED',
                'POST_REPORT_REMOVED', 'POST_REPORT_KEPT', 'COMMENT_REPORT_REMOVED', 'COMMENT_REPORT_KEPT'
              ))
              and (c.hidden_at is null or r.type in ('COMMENT_HIDDEN', 'COMMENT_RESTORED', 'WARNED', 'WRITE_SUSPENDED'))
            limit :maxCount
        ) unseen
        """,
        nativeQuery = true
    )
    fun countUnseen(recipientId: Long, lastSeenId: Long, maxCount: Int): Int

    @Query("select max(r.id) from Reaction r where r.recipientId = :recipientId")
    fun findMaxIdByRecipientId(recipientId: Long): Long?

    @Modifying
    @Query(
        """
        update Reaction r set r.readAt = :readAt
        where r.id = :reactionId
          and r.recipientId = :recipientId
          and r.canceled = false
          and r.readAt is null
        """
    )
    fun markRead(reactionId: Long, recipientId: Long, readAt: Instant): Int

    @Query(
        """
        select count(r) > 0 from Reaction r
        join r.actor a
        join r.post p
        left join r.comment c
        where r.id = :reactionId
          and r.recipientId = :recipientId
          and r.canceled = false
          and a.withdrawnAt is null
          and p.deletedAt is null and p.author.withdrawnAt is null
          and (p.hiddenAt is null or r.type in (
            POST_HIDDEN, POST_RESTORED, WARNED, WRITE_SUSPENDED,
            POST_REPORT_REMOVED, POST_REPORT_KEPT, COMMENT_REPORT_REMOVED, COMMENT_REPORT_KEPT
          ))
          and (c.hiddenAt is null or r.type in (COMMENT_HIDDEN, COMMENT_RESTORED, WARNED, WRITE_SUSPENDED))
        """
    )
    fun existsVisible(reactionId: Long, recipientId: Long): Boolean
}
