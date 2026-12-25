package com.neup.server.common

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CleanupRunnerTest {

    private var attempts = 0

    @Test
    fun `성공하면 다시 하지 않는다`() {
        CleanupRunner.runWithRetry("시험") { attempts++ }

        assertEquals(1, attempts)
    }

    @Test
    fun `한 번 실패하면 바로 한 번 더 하고 예외를 내지 않는다`() {
        CleanupRunner.runWithRetry("시험") {
            attempts++
            check(attempts > 1)
        }

        assertEquals(2, attempts)
    }

    @Test
    fun `두 번 모두 실패하면 더 하지 않고 마지막 예외를 그대로 낸다`() {
        val exception = assertFailsWith<IllegalStateException> {
            CleanupRunner.runWithRetry("시험") {
                attempts++
                error("실패 $attempts")
            }
        }

        assertEquals("실패 2", exception.message)
        assertEquals(2, attempts)
    }
}
