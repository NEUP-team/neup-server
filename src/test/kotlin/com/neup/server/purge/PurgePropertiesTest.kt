package com.neup.server.purge

import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertFailsWith

class PurgePropertiesTest {

    @Test
    fun `보관 기간이 7일보다 짧으면 서버를 켜지 않는다`() {
        val valid = Duration.ofDays(7)
        val tooShort = valid.minusSeconds(1)

        PurgeProperties(true, valid, valid)
        assertFailsWith<IllegalArgumentException> { PurgeProperties(true, tooShort, valid) }
        assertFailsWith<IllegalArgumentException> { PurgeProperties(true, valid, tooShort) }
    }
}
