package com.neup.server.sanction

import org.springframework.data.repository.Repository

interface UserSanctionRepository : Repository<UserSanction, Long> {

    fun findByUserId(userId: Long): UserSanction?

    fun existsByUserIdAndBannedAtIsNotNull(userId: Long): Boolean
}
