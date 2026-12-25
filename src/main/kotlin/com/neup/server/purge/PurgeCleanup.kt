package com.neup.server.purge

import com.neup.server.common.CleanupRunner
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.TimeUnit

@Component
class PurgeCleanup(private val purgeService: PurgeService) {

    // 요청이 없으면 서버가 꺼져 정해 둔 시각에 실행되지 않을 수 있으므로, 켜질 때 바로 한 번 실행하고 켜져 있는 동안 반복합니다.
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    fun purgeExpired() {
        CleanupRunner.runWithRetry("기한이 지난 계정과 글") {
            val startedAt = System.nanoTime()
            val userIds = purgeService.findExpiredUserIds()
            val userFailures = purgeEach("계정", startedAt, userIds, purgeService::purgeUserIfExpired)
            val postIds = purgeService.findExpiredPostIds()
            val postFailures = purgeEach("글", startedAt, postIds, purgeService::purgePostIfExpired)
            (userFailures + postFailures).firstOrNull()?.let { throw it }
        }
    }

    // 하나가 계속 실패해도 나머지는 지우고, 다른 정리가 밀리지 않게 시간이 지나면 남은 것은 다음 정리에서 지웁니다.
    private fun purgeEach(
        name: String,
        startedAt: Long,
        ids: List<Long>,
        purge: (Long) -> Boolean
    ): List<RuntimeException> {
        val failures = mutableListOf<RuntimeException>()
        var purgedCount = 0
        for (id in ids) {
            if (System.nanoTime() - startedAt > MAX_RUN_TIME.toNanos()) break
            try {
                if (purge(id)) purgedCount++
            } catch (e: RuntimeException) {
                failures += e
            }
        }
        // 되돌릴 수 없는 삭제라, 잘못 지워졌을 때 언제 얼마나 지웠는지 찾을 수 있게 수만 남깁니다.
        if (purgedCount > 0) log.info("기한이 지난 {} {}개를 완전히 지움", name, purgedCount)
        return failures
    }

    companion object {
        private val log = LoggerFactory.getLogger(PurgeCleanup::class.java)
        private val MAX_RUN_TIME: Duration = Duration.ofSeconds(20)
    }
}
