package com.neup.server.common.ratelimit

import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RateLimiterTest {

    private val start = Instant.parse("2026-12-21T15:00:10Z")

    @Test
    fun `한도 안의 요청은 받고 넘는 요청은 막는다`() {
        val limiter = RateLimiter(properties(maxTrackedClients = 10), fixedClock(start))
        assertTrue(limiter.tryAcquire("a", 2))
        assertTrue(limiter.tryAcquire("a", 2))
        assertFalse(limiter.tryAcquire("a", 2))
    }

    @Test
    fun `다음 1분이 되면 다시 받는다`() {
        val clock = MutableClock(start)
        val limiter = RateLimiter(properties(maxTrackedClients = 10), clock)
        assertTrue(limiter.tryAcquire("a", 1))
        assertFalse(limiter.tryAcquire("a", 1))
        clock.now = start.plusSeconds(60)
        assertTrue(limiter.tryAcquire("a", 1))
    }

    @Test
    fun `같은 1분이 끝날 때까지는 다시 받지 않는다`() {
        val clock = MutableClock(start)
        val limiter = RateLimiter(properties(maxTrackedClients = 10), clock)
        assertTrue(limiter.tryAcquire("a", 1))
        clock.now = start.plusSeconds(49)
        assertFalse(limiter.tryAcquire("a", 1))
        clock.now = start.plusSeconds(50)
        assertTrue(limiter.tryAcquire("a", 1))
    }

    @Test
    fun `추적 중인 클라이언트가 가득 차면 지난 기록을 지우고 그래도 차 있으면 새 클라이언트를 막는다`() {
        val clock = MutableClock(start)
        val limiter = RateLimiter(properties(maxTrackedClients = 1), clock)
        assertTrue(limiter.tryAcquire("a", 5))
        assertFalse(limiter.tryAcquire("b", 5))
        clock.now = start.plusSeconds(60)
        assertTrue(limiter.tryAcquire("b", 5))
    }

    @Test
    fun `Retry-After는 다음 1분까지 남은 초다`() {
        val limiter = RateLimiter(properties(maxTrackedClients = 10), fixedClock(start))
        assertEquals(50, limiter.secondsUntilNextWindow())
    }

    private fun properties(maxTrackedClients: Int) = RateLimitProperties(
        authPerMinute = 1,
        writePerMinute = 1,
        readPerMinute = 1,
        searchPerMinute = 1,
        maxTrackedClients = maxTrackedClients
    )

    private fun fixedClock(instant: Instant): Clock = Clock.fixed(instant, ZoneOffset.UTC)

    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }
}
