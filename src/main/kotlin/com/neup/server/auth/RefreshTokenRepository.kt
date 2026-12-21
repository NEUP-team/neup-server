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

    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt < :now or t.usedAt < :usedBefore")
    fun deleteStale(now: Instant, usedBefore: Instant): Int
}
