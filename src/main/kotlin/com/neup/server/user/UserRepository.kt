package com.neup.server.user

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface UserRepository : JpaRepository<User, Long> {

    fun findByProviderAndProviderUserId(provider: AuthProvider, providerUserId: String): User?

    @Query("select count(u) > 0 from User u where lower(u.nickname) = lower(:nickname) and u.id <> :userId")
    fun existsNicknameOfOtherUser(nickname: String, userId: Long): Boolean

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :userId")
    fun findByIdForUpdate(userId: Long): User?

    @Query("select u.lastSeenReactionId from User u where u.id = :userId")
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
