package com.neup.server.common.ratelimit

import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.dao.QueryTimeoutException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RequestBlockerTest {

    private val start = Instant.parse("2026-12-23T15:00:00Z")
    private val clock = MutableClock(start)
    private val service = mock(RequestBlockService::class.java)
    private val target = BlockTarget(BlockTargetType.IP, "203.0.113.1")

    @Test
    fun `공격 중에도 차단 목록은 정한 간격마다 한 번만 읽는다`() {
        val blocker = blocker()
        repeat(100) { blocker.secondsUntilUnblocked(target) }
        verify(service, times(1)).getActiveBlocks()
        clock.now = start.plusSeconds(30)
        repeat(100) { blocker.secondsUntilUnblocked(target) }
        verify(service, times(2)).getActiveBlocks()
    }

    @Test
    fun `목록을 읽지 못하면 앞서 읽은 차단을 유지한다`() {
        val blocker = blocker()
        `when`(service.getActiveBlocks())
            .thenReturn(listOf(blockUntil(start.plusSeconds(100))))
            .thenThrow(QueryTimeoutException("timeout"))
        assertEquals(100, blocker.secondsUntilUnblocked(target))
        clock.now = start.plusSeconds(40)
        assertEquals(60, blocker.secondsUntilUnblocked(target))
    }

    @Test
    fun `목록을 다시 읽기 전이라도 끝나는 시각이 지나면 풀린다`() {
        val blocker = blocker()
        `when`(service.getActiveBlocks()).thenReturn(listOf(blockUntil(start.plusSeconds(10))))
        assertEquals(10, blocker.secondsUntilUnblocked(target))
        clock.now = start.plusSeconds(10)
        assertNull(blocker.secondsUntilUnblocked(target))
    }

    @Test
    fun `기준 시간이 지나면 거절 횟수를 처음부터 센다`() {
        val blocker = blocker()
        repeat(2) { blocker.recordRejection(target) }
        clock.now = start.plus(Duration.ofMinutes(10))
        repeat(2) { blocker.recordRejection(target) }
        verify(service, never()).block(target)
        blocker.recordRejection(target)
        verify(service, times(1)).block(target)
    }

    @Test
    fun `차단을 저장하지 못하면 같은 기준 시간 안에 DB를 다시 부르지 않는다`() {
        val blocker = blocker()
        `when`(service.block(target)).thenThrow(QueryTimeoutException("timeout"))
        repeat(50) { blocker.recordRejection(target) }
        verify(service, times(1)).block(target)
    }

    @Test
    fun `세는 대상이 가득 차면 새 대상을 세지 않고 시간이 지난 기록을 비운다`() {
        val blocker = blocker(maxTrackedClients = 1)
        val other = BlockTarget(BlockTargetType.IP, "203.0.113.2")
        blocker.recordRejection(target)
        repeat(5) { blocker.recordRejection(other) }
        verify(service, never()).block(other)
        clock.now = start.plus(Duration.ofMinutes(10))
        repeat(3) { blocker.recordRejection(other) }
        verify(service, times(1)).block(other)
    }

    private fun blocker(maxTrackedClients: Int = 10) = RequestBlocker(
        requestBlockService = service,
        properties = RequestBlockProperties(
            rejectionThreshold = 3,
            rejectionWindow = Duration.ofMinutes(10),
            blockDuration = Duration.ofHours(24),
            refreshInterval = Duration.ofSeconds(30),
            maxLoadedBlocks = 100,
            expiredRetention = Duration.ofDays(30)
        ),
        rateLimitProperties = RateLimitProperties(
            authPerMinute = 1,
            writePerMinute = 1,
            readPerMinute = 1,
            searchPerMinute = 1,
            maxTrackedClients = maxTrackedClients
        ),
        clock = clock
    )

    private fun blockUntil(expiresAt: Instant) =
        RequestBlock(target.type, target.value, RequestBlockAction.BLOCK, start, expiresAt)

    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }
}
