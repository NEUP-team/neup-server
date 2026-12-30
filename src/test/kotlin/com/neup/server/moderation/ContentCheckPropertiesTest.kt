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
    fun `프로젝트 없이 AI 검사를 켜거나 하루 한도가 0보다 작으면 서버를 켜지 않는다`() {
        properties(isAiEnabled = false, projectId = "", maxChecks = 0)
        properties(isAiEnabled = true, projectId = "test")
        assertFailsWith<IllegalArgumentException> { properties(isAiEnabled = true, projectId = " ") }
        assertFailsWith<IllegalArgumentException> { properties(maxChecks = -1) }
    }

    @Test
    fun `링크 한도가 무료 범위를 벗어나거나 한 번에 검사하는 수보다 작으면 서버를 켜지 않는다`() {
        properties(maxLinks = 0, maxUserLinks = 8)
        properties(maxLinks = 3_000)
        assertFailsWith<IllegalArgumentException> { properties(maxLinks = 3_001) }
        assertFailsWith<IllegalArgumentException> { properties(maxLinks = -1) }
        assertFailsWith<IllegalArgumentException> { properties(maxUserLinks = 7) }
    }

    private fun properties(
        maxUnitsPerUser: Int = 5,
        maxGoogleUnits: Int = 5,
        isAiEnabled: Boolean = false,
        projectId: String = "",
        maxChecks: Int = 1,
        maxLinks: Int = 1,
        maxUserLinks: Int = 8
    ): ContentCheckProperties {
        val timeout = Duration.ofSeconds(1)
        val google = ContentCheckProperties.Google(false, "http://localhost", "http://localhost", maxGoogleUnits, timeout, timeout)
        val ai = ContentCheckProperties.Ai(
            isAiEnabled, false, "http://localhost", projectId, maxChecks, 1, timeout
        )
        val link = ContentCheckProperties.Link(false, "http://localhost", maxLinks, maxUserLinks, timeout)
        return ContentCheckProperties(maxUnitsPerUser, Duration.ofMinutes(1), Duration.ofDays(30), google, ai, link)
    }
}
