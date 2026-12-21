package com.neup.server.common.ratelimit

import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

@Component
class RateLimiter(
    private val properties: RateLimitProperties,
    private val clock: Clock
) {

    private val windows = ConcurrentHashMap<String, Window>()

    fun tryAcquire(key: String, limitPerMinute: Int): Boolean {
        val minute = currentMinute()
        if (!windows.containsKey(key) && windows.size >= properties.maxTrackedClients) {
            windows.entries.removeIf { it.value.minute < minute }
            // 정리한 뒤에도 가득 차 있으면 메모리를 지키기 위해 새 클라이언트를 받지 않습니다.
            if (windows.size >= properties.maxTrackedClients) return false
        }
        val window = windows.compute(key) { _, current ->
            if (current == null || current.minute != minute) Window(minute, 1) else current.copy(count = current.count + 1)
        } ?: return false
        return window.count <= limitPerMinute
    }

    fun secondsUntilNextWindow(): Long {
        val nowSeconds = clock.instant().epochSecond
        val elapsedInMinute = nowSeconds % SECONDS_PER_MINUTE
        return SECONDS_PER_MINUTE - elapsedInMinute
    }

    private fun currentMinute(): Long = clock.instant().epochSecond / SECONDS_PER_MINUTE

    private data class Window(
        val minute: Long,
        val count: Int
    )

    companion object {
        private const val SECONDS_PER_MINUTE = 60L
    }
}
