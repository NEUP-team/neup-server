package com.neup.server.moderation

import org.slf4j.LoggerFactory
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class RunningCheck(
    private val name: String,
    private val future: Future<CheckOutcome?>,
    private val deadline: Long
) {

    // 연결, 토큰, 응답을 모두 합친 시간을 막습니다. 답을 조금씩 흘려보내면 읽기 제한만으로는 끝나지 않습니다.
    fun await(): CheckOutcome? =
        try {
            future.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            log.warn("{}가 제때 끝나지 않음", name)
            cancel()
            null
        } catch (e: ExecutionException) {
            log.error("{} 중 예상하지 못한 오류. cause={}", name, (e.cause ?: e).javaClass.name)
            null
        }

    fun cancel() {
        future.cancel(true)
    }

    companion object {
        private val log = LoggerFactory.getLogger(RunningCheck::class.java)
    }
}
