package com.neup.server.common.ratelimit

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface RequestBlockRepository : JpaRepository<RequestBlock, Long> {

    // 상한을 넘어도 차단하지 않기로 한 대상은 빠지지 않게 ALLOW를 먼저 읽습니다.
    @Query(
        """
        select b from RequestBlock b
        where b.expiresAt is null or b.expiresAt > :now
        order by case when b.action = com.neup.server.common.ratelimit.RequestBlockAction.ALLOW then 0 else 1 end,
            b.createdAt desc
        """
    )
    fun findActive(now: Instant, limit: Limit): List<RequestBlock>

    // 아직 유효한 줄은 건드리지 않아, 운영자가 바꾼 기간이나 ALLOW를 자동 차단이 덮어쓰지 못합니다.
    @Modifying
    @Query(
        value = """
        insert into request_blocks (target_type, target, action, created_at, expires_at)
        values (:targetType, :target, 'BLOCK', :now, :expiresAt)
        on conflict (target_type, target) do update
        set action = 'BLOCK', created_at = excluded.created_at, expires_at = excluded.expires_at
        where request_blocks.expires_at <= :now
        """,
        nativeQuery = true
    )
    fun insertOrRenewExpired(targetType: String, target: String, now: Instant, expiresAt: Instant): Int

    @Modifying
    @Query("delete from RequestBlock b where b.expiresAt < :expiredBefore")
    fun deleteExpired(expiredBefore: Instant): Int
}
