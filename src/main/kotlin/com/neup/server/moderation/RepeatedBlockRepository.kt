package com.neup.server.moderation

import com.neup.server.user.User
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import java.time.Instant

interface RepeatedBlockRepository : Repository<User, Long> {

    // 이 줄을 잠그므로 막은 내용을 저장하기 전에 불러야, 동시에 막혀도 서로를 빠뜨리지 않고 셉니다.
    @Modifying
    @Query(
        value = """
        insert into blocked_content_counts as counts (user_id, total_count, updated_at)
        values (:userId, 1, :now)
        on conflict (user_id) do update
        set total_count = counts.total_count + 1, updated_at = excluded.updated_at
        """,
        nativeQuery = true
    )
    fun addBlock(userId: Long, now: Instant): Int

    // 앞 정지 뒤에 막힌 것만 세어, 운영자가 먼저 풀어 준 사람이 한 번 더 막혔다고 바로 다시 정지되지 않게 합니다.
    @Modifying
    @Query(
        value = """
        update blocked_content_counts counts
        set write_suspended_at = :now, write_suspended_until = :suspendedUntil
        where counts.user_id = :userId
          and (counts.write_suspended_until is null or counts.write_suspended_until <= :now)
          and (
              select count(*) from blocked_contents b
              where b.user_id = :userId
                and b.target_type in ('POST', 'COMMENT')
                and b.created_at > :countedAfter
                and (counts.write_suspended_at is null or b.created_at > counts.write_suspended_at)
          ) >= :threshold
        """,
        nativeQuery = true
    )
    fun suspendWritingIfRepeated(
        userId: Long,
        countedAfter: Instant,
        threshold: Int,
        now: Instant,
        suspendedUntil: Instant
    ): Int

    // 그대로 두기로 한 사람은 그 뒤로 기준만큼 더 막혀야 다시 확인 전으로 돌립니다.
    @Modifying
    @Query(
        value = """
        insert into flagged_users as flagged (user_id, blocked_count, created_at)
        select user_id, total_count, :now from blocked_content_counts
        where user_id = :userId and total_count >= :threshold
        on conflict (user_id) do update
        set status = 'WAITING',
            blocked_count = excluded.blocked_count,
            created_at = case when flagged.status = 'WAITING' then flagged.created_at else excluded.created_at end
        where flagged.status = 'WAITING'
           or (flagged.status = 'KEPT' and excluded.blocked_count >= flagged.blocked_count + :threshold)
        """,
        nativeQuery = true
    )
    fun flagUserIfRepeated(userId: Long, threshold: Int, now: Instant): Int
}
