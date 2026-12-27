package com.neup.server.moderation

import com.neup.server.common.CleanupRunner
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

@Component
class ContentCheckCleanup(private val contentCheckStore: ContentCheckStore) {

    // 요청이 없으면 서버가 꺼져 정해 둔 시각에 실행되지 않을 수 있으므로, 켜질 때 바로 한 번 실행하고 켜져 있는 동안 반복합니다.
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    fun deleteExpired() {
        CleanupRunner.runWithRetry("보관 기간이 지난 막은 내용") { contentCheckStore.deleteExpired() }
    }
}
