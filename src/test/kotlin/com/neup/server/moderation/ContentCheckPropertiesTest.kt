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

    @Test
    fun `프로젝트 없이 AI 비난 검사를 켜거나 하루 한도가 0보다 작으면 서버를 켜지 않는다`() {
        properties(isBashingEnabled = false, projectId = "", maxChecks = 0)
        properties(isBashingEnabled = true, projectId = "test")
        assertFailsWith<IllegalArgumentException> { properties(isBashingEnabled = true, projectId = " ") }
        assertFailsWith<IllegalArgumentException> { properties(maxChecks = -1) }
    }

    private fun properties(
        maxUnitsPerUser: Int = 5,
        maxGoogleUnits: Int = 5,
        isBashingEnabled: Boolean = false,
        projectId: String = "",
        maxChecks: Int = 1
    ): ContentCheckProperties {
        val timeout = Duration.ofSeconds(1)
        val google = ContentCheckProperties.Google(false, "http://localhost", "http://localhost", maxGoogleUnits, timeout, timeout)
        val bashing = ContentCheckProperties.Bashing(
            isBashingEnabled, false, "http://localhost", projectId, maxChecks, 1, timeout
        )
        return ContentCheckProperties(maxUnitsPerUser, Duration.ofMinutes(1), Duration.ofDays(30), google, bashing)
    }
}
