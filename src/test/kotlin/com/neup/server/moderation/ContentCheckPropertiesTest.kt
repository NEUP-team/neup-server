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
    fun `조직이나 연결 규칙 없이 AI 검사를 켜거나 하루 한도가 0보다 작으면 서버를 켜지 않는다`() {
        properties(isAiEnabled = false, organizationId = "", federationRuleId = "", maxChecks = 0)
        properties(isAiEnabled = true, organizationId = "test", federationRuleId = "test")
        assertFailsWith<IllegalArgumentException> {
            properties(isAiEnabled = true, organizationId = " ", federationRuleId = "test")
        }
        assertFailsWith<IllegalArgumentException> {
            properties(isAiEnabled = true, organizationId = "test", federationRuleId = " ")
        }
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

    @Test
    fun `한 번 막혔다고 정지하거나 지운 기록까지 세는 설정이면 서버를 켜지 않는다`() {
        properties(suspendThreshold = 2, countWindow = Duration.ofDays(30), reviewThreshold = 1)
        assertFailsWith<IllegalArgumentException> { properties(suspendThreshold = 1) }
        assertFailsWith<IllegalArgumentException> { properties(countWindow = Duration.ofDays(31)) }
        assertFailsWith<IllegalArgumentException> { properties(reviewThreshold = 0) }
    }

    private fun properties(
        maxUnitsPerUser: Int = 5,
        maxGoogleUnits: Int = 5,
        isAiEnabled: Boolean = false,
        organizationId: String = "",
        federationRuleId: String = "",
        maxChecks: Int = 1,
        maxLinks: Int = 1,
        maxUserLinks: Int = 8,
        suspendThreshold: Int = 5,
        countWindow: Duration = Duration.ofDays(1),
        reviewThreshold: Int = 30
    ): ContentCheckProperties {
        val timeout = Duration.ofSeconds(1)
        val google = ContentCheckProperties.Google(false, "http://localhost", "http://localhost", maxGoogleUnits, timeout, timeout)
        val ai = ContentCheckProperties.Ai(
            enabled = isAiEnabled,
            blockEnabled = false,
            url = "http://localhost",
            model = "test",
            identityTokenUrl = "http://localhost",
            tokenUrl = "http://localhost",
            organizationId = organizationId,
            federationRuleId = federationRuleId,
            maxChecksPerDay = maxChecks,
            maxChecksPerUserPerDay = 1,
            timeout = timeout
        )
        val link = ContentCheckProperties.Link(false, "http://localhost", maxLinks, maxUserLinks, timeout)
        return ContentCheckProperties(
            maxUnitsPerUserPerDay = maxUnitsPerUser,
            wordRefreshInterval = Duration.ofMinutes(1),
            blockedContentRetention = Duration.ofDays(30),
            repeatedBlock = ContentCheckProperties.RepeatedBlock(
                suspendThreshold, countWindow, Duration.ofDays(1), reviewThreshold
            ),
            google = google,
            ai = ai,
            link = link
        )
    }
}
