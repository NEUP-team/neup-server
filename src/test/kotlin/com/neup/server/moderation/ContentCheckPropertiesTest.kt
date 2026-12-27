package com.neup.server.moderation

import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertFailsWith

class ContentCheckPropertiesTest {

    @Test
    fun `가장 긴 글도 검사할 수 없는 한도면 서버를 켜지 않는다`() {
        properties(maxUnitsPerUser = 5, maxGoogleUnits = 5)
        assertFailsWith<IllegalArgumentException> { properties(maxUnitsPerUser = 4, maxGoogleUnits = 5) }
        assertFailsWith<IllegalArgumentException> { properties(maxUnitsPerUser = 5, maxGoogleUnits = 4) }
    }

    private fun properties(maxUnitsPerUser: Int, maxGoogleUnits: Int): ContentCheckProperties {
        val timeout = Duration.ofSeconds(1)
        val google = ContentCheckProperties.Google(false, "http://localhost", "http://localhost", maxGoogleUnits, timeout, timeout)
        return ContentCheckProperties(maxUnitsPerUser, Duration.ofMinutes(1), Duration.ofDays(30), google)
    }
}
