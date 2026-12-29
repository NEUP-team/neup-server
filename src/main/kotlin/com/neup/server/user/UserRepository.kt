package com.neup.server.user

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface UserRepository : JpaRepository<User, Long> {

    fun findByProviderAndProviderUserId(provider: AuthProvider, providerUserId: String): User?

    // 같은 계정의 동시 로그인이나 닉네임 중복, 막은 닉네임이면 오류 대신 0을 돌려줘, 트랜잭션을 깨지 않고 다시 시도할 수 있게 합니다.
    @Modifying
    @Query(
        value = """
        insert into users (provider, provider_user_id, nickname, has_temporary_nickname, created_at)
        select :provider, :providerUserId, :nickname, true, :createdAt
        where not exists (
            select 1 from blocked_nicknames where lower(nickname) = lower(:nickname) and not is_allowed
        )
        on conflict do nothing
        """,
        nativeQuery = true
    )
    fun insertWithTemporaryNickname(provider: String, providerUserId: String, nickname: String, createdAt: Instant): Int

    @Query("select count(u) > 0 from User u where lower(u.nickname) = lower(:nickname) and u.id <> :userId")
    fun existsNicknameOfOtherUser(nickname: String, userId: Long): Boolean

    fun findByIdAndWithdrawnAtIsNull(userId: Long): User?

    fun existsByIdAndWithdrawnAtIsNull(userId: Long): Boolean

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :userId and u.withdrawnAt is null")
    fun findActiveByIdForUpdate(userId: Long): User?

    // 동시에 여러 번 탈퇴하거나 되돌려도 한 번만 성공하도록 실제로 바꾼 줄 수를 돌려줍니다.
    @Modifying
    @Query("update User u set u.withdrawnAt = :withdrawnAt where u.id = :userId and u.withdrawnAt is null")
    fun withdraw(userId: Long, withdrawnAt: Instant): Int

    @Modifying
    @Query("update User u set u.withdrawnAt = null where u.id = :userId and u.withdrawnAt is not null")
    fun restore(userId: Long): Int

    @Query("select u.lastSeenReactionId from User u where u.id = :userId and u.withdrawnAt is null")
    fun findLastSeenReactionIdById(userId: Long): Long?

    // 늦게 도착한 봤음 처리가 더 앞의 값으로 되돌리지 않게 커질 때만 바꿉니다.
    @Modifying
    @Query(
        """
        update User u set u.lastSeenReactionId = :reactionId
        where u.id = :userId and u.lastSeenReactionId < :reactionId
        """
    )
    fun raiseLastSeenReactionId(userId: Long, reactionId: Long): Int
}
