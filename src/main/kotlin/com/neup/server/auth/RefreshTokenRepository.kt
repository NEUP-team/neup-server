package com.neup.server.auth

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface RefreshTokenRepository : JpaRepository<RefreshToken, Long> {

    // 같은 토큰으로 동시에 두 번 재발급받지 못하게 행을 잠그고 읽습니다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findByTokenHash(tokenHash: String): RefreshToken?

    fun findAllByUserIdOrderByCreatedAtDesc(userId: Long): List<RefreshToken>

    fun findAllByUserIdAndUsedAtIsNullOrderByCreatedAtDesc(userId: Long): List<RefreshToken>

    @Modifying
    @Query("delete from RefreshToken t where t.userId = :userId")
    fun deleteAllByUserId(userId: Long): Int

    // 재발급 중이거나 다른 인스턴스가 지우는 줄은 기다리지 않고 건너뛰어, 정리가 로그인 요청과 서로 막지 않게 합니다.
    @Modifying
    @Query(
        value = """
        delete from refresh_tokens
        where id = any(array(
            select id from refresh_tokens
            where expires_at < :now
            order by expires_at
            limit :maxCount
            for update skip locked
        ))
        """,
        nativeQuery = true
    )
    fun deleteExpired(now: Instant, maxCount: Int): Int

    @Modifying
    @Query(
        value = """
        delete from refresh_tokens
        where id = any(array(
            select id from refresh_tokens
            where id in (
                select id from refresh_tokens
                where user_id = :userId and used_at < :usedBefore
                order by used_at desc
                offset :keepCount
            )
            for update skip locked
        ))
        """,
        nativeQuery = true
    )
    fun deleteOldestUsed(userId: Long, usedBefore: Instant, keepCount: Int): Int
}
