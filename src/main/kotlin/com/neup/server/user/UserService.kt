package com.neup.server.user

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class UserService(
    private val userRepository: UserRepository,
    private val clock: Clock
) {

    @Transactional
    fun findOrCreate(provider: AuthProvider, providerUserId: String): Long {
        val existing = userRepository.findByProviderAndProviderUserId(provider, providerUserId)
        if (existing != null) return existing.id
        val created = userRepository.save(User(provider, providerUserId, clock.instant()))
        return created.id
    }
}
