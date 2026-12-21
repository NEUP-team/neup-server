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
        join fetch r.actor
        join fetch r.post
        left join fetch r.comment
        where r.recipientId = :recipientId
          and r.canceled = false
          and (:cursor is null or r.id < :cursor)
        order by r.id desc
        """
    )
    fun findPage(recipientId: Long, cursor: Long?, limit: Limit): List<Reaction>
}
