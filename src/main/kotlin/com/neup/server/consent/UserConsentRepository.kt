package com.neup.server.consent

import org.springframework.data.jpa.repository.JpaRepository

interface UserConsentRepository : JpaRepository<UserConsent, Long> {

    fun findByUserId(userId: Long): UserConsent?
}
