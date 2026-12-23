package com.neup.server.auth

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class RefreshTokenCleanup(private val authService: AuthService) {

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    fun deleteExpiredRefreshTokens() {
        authService.deleteExpiredRefreshTokens()
    }
}
