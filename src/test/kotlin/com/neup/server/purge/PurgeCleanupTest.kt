package com.neup.server.purge

import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import kotlin.test.assertFailsWith

class PurgeCleanupTest {

    private val purgeService = mock(PurgeService::class.java)
    private val purgeCleanup = PurgeCleanup(purgeService)

    @Test
    fun `하나를 지우지 못해도 나머지를 지우고, 두 번 모두 실패하면 예외를 낸다`() {
        `when`(purgeService.findExpiredUserIds()).thenReturn(listOf(1L, 2L))
        `when`(purgeService.findExpiredPostIds()).thenReturn(listOf(3L))
        `when`(purgeService.purgeUserIfExpired(1L)).thenThrow(IllegalStateException("시험"))

        assertFailsWith<IllegalStateException> { purgeCleanup.purgeExpired() }

        verify(purgeService, times(2)).purgeUserIfExpired(1L)
        verify(purgeService, times(2)).purgeUserIfExpired(2L)
        verify(purgeService, times(2)).purgePostIfExpired(3L)
    }
}
