package com.neup.server.auth

import org.springframework.data.jpa.repository.JpaRepository

interface RefreshTokenRepository : JpaRepository<RefreshToken, Long> {

    fun findAllByUserIdOrderByCreatedAtDesc(userId: Long): List<RefreshToken>
}
