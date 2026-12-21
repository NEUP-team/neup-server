package com.neup.server.user

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface UserRepository : JpaRepository<User, Long> {

    fun findByProviderAndProviderUserId(provider: AuthProvider, providerUserId: String): User?

    @Query("select count(u) > 0 from User u where lower(u.nickname) = lower(:nickname) and u.id <> :userId")
    fun existsNicknameOfOtherUser(nickname: String, userId: Long): Boolean

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :userId")
    fun findByIdForUpdate(userId: Long): User?
}
