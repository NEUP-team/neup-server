package com.neup.server.auth

import com.neup.server.common.CleanupRunner
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

@Component
class RefreshTokenCleanup(private val authService: AuthService) {

    // 요청이 없으면 서버가 꺼져 정해 둔 시각에 실행되지 않을 수 있으므로, 켜질 때 바로 한 번 실행하고 켜져 있는 동안 반복합니다.
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    fun deleteExpiredRefreshTokens() {
        CleanupRunner.runWithRetry("만료된 로그인 토큰") { authService.deleteExpiredRefreshTokens() }
    }
}
