package com.neup.server.common.ratelimit

import com.neup.server.common.CleanupRunner
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

@Component
class RequestBlockCleanup(private val requestBlockService: RequestBlockService) {

    // IP는 개인정보라 끝난 차단을 계속 남겨 두지 않습니다. 서버가 꺼져 있던 동안 밀린 것도 지우게 켜질 때 바로 한 번 실행합니다.
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    fun deleteExpiredBlocks() {
        CleanupRunner.runWithRetry("끝난 차단") { requestBlockService.deleteExpiredBlocks() }
    }
}
