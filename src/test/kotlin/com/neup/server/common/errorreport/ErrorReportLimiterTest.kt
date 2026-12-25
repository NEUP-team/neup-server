package com.neup.server.common.errorreport

import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ErrorReportLimiterTest {

    private val clock = MutableClock(Instant.parse("2026-12-25T00:00:00Z"))
    private val limiter = ErrorReportLimiter(
        ErrorReportProperties(
            dsn = "",
            environment = "test",
            release = "",
            maxSameErrorsPerDay = 2,
            maxErrorsPerDay = 5
        ),
        clock
    )

    @Test
    fun `같은 오류가 하루 한도를 넘으면 막고 다른 오류는 받는다`() {
        assertTrue(limiter.tryAcquire("a"))
        assertTrue(limiter.tryAcquire("a"))
        assertFalse(limiter.tryAcquire("a"))
        assertTrue(limiter.tryAcquire("b"))
    }

    @Test
    fun `서로 다른 오류도 모두 합쳐 하루 한도를 넘으면 막는다`() {
        repeat(5) { assertTrue(limiter.tryAcquire("error-$it")) }

        assertFalse(limiter.tryAcquire("error-5"))
    }

    @Test
    fun `날짜가 바뀌면 다시 받는다`() {
        repeat(5) { limiter.tryAcquire("error-$it") }
        clock.now += Duration.ofDays(1)

        assertTrue(limiter.tryAcquire("error-0"))
    }

    @Test
    fun `동시에 몰려도 한도를 넘지 않는다`() {
        val accepted = AtomicInteger()
        val executor = Executors.newFixedThreadPool(8)
        repeat(200) { index ->
            executor.execute { if (limiter.tryAcquire("error-$index")) accepted.incrementAndGet() }
        }
        executor.shutdown()

        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(5, accepted.get())
    }

    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = now
    }
}
