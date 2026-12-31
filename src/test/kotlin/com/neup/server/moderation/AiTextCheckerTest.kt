package com.neup.server.moderation

import com.jayway.jsonpath.JsonPath
import com.neup.server.moderation.FakeAiServer.Companion.answer
import com.neup.server.moderation.FakeAiServer.Companion.reply
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(OutputCaptureExtension::class)
class AiTextCheckerTest {

    private val server = FakeAiServer()

    @AfterEach
    fun close() {
        server.close()
    }

    @Test
    fun `막기를 끄면 나쁜 글도 확인 목록에만 넣고, 켜면 막는다`() {
        server.respond = { it.answer("BLOCK") }

        assertEquals(CheckOutcome(CheckLevel.REVIEW, listOf("AI 나쁜 글")), check(blockEnabled = false))
        assertEquals(CheckOutcome(CheckLevel.BLOCK, listOf("AI 나쁜 글")), check(blockEnabled = true))
    }

    @Test
    fun `생각한 내용에 다른 답이 있어도 마지막 답만 읽는다`() {
        server.respond = {
            val content = """[{"type":"text","text":"BLOCK"},{"type":"text","text":"ALLOW"},{"type":"thinking","text":"BLOCK"}]"""
            it.reply(200, """{"content":$content,"stop_reason":"end_turn"}""")
        }

        assertEquals(CheckOutcome.PASS, check(blockEnabled = true))
    }

    @Test
    fun `토큰을 받지 못하면 AI와 Google에 보내지도 링크를 물어보지도 않고 검사하지 못한 것으로 본다`() {
        server.respondToken = { it.reply(200, "") }
        server.respondIdentityToken = { it.reply(200, "") }
        server.respondGoogle = { error("토큰 없이 보냄") }
        val properties = properties(blockEnabled = true)
        val googleTextChecker = GoogleTextChecker(properties, GoogleAccessTokenProvider(properties, Clock.systemUTC()))
        val linkChecker = LinkChecker(properties, GoogleAccessTokenProvider(properties, Clock.systemUTC()))

        assertNull(check(blockEnabled = true))
        assertNull(googleTextChecker.check("뜨개질"))
        assertNull(linkChecker.start(listOf("https://example.com")).single().await())
        linkChecker.close()
        assertEquals(2, server.tokenRequests.get())
        assertTrue(server.aiTokenRequests.isEmpty())
        assertTrue(server.requests.isEmpty())
        assertTrue(server.linkRequests.isEmpty())
    }

    @Test
    fun `신분 확인 토큰을 Anthropic 토큰으로 바꾸지 못하면 글을 보내지 않고 이유와 토큰은 로그에 남기지 않는다`(output: CapturedOutput) {
        server.respondAiToken = { it.reply(401, """{"error":"비밀 이유"}""") }
        assertNull(check(blockEnabled = true))
        server.respondAiToken = { it.reply(500, "{}") }
        assertNull(check(blockEnabled = true))
        server.respondAiToken = { it.reply(200, "") }
        assertNull(check(blockEnabled = true))

        assertEquals(3, server.aiTokenRequests.size)
        assertTrue(server.requests.isEmpty())
        assertContains(output.all, "AI 검사가 거절됨. status=401")
        assertFalse(output.all.contains("비밀 이유"))
        assertFalse(output.all.contains("test-identity-token"))
    }

    @Test
    fun `Anthropic 토큰은 정해진 형식으로 받아 끝나기 1분 전까지 다시 쓴다`() {
        val now = Instant.parse("2027-01-01T00:00:00Z")
        val clock = mock(Clock::class.java)
        val tokenProvider = AnthropicAccessTokenProvider(properties(blockEnabled = false), clock)

        `when`(clock.instant()).thenReturn(now)
        assertEquals("test-ai-token", tokenProvider.find())
        `when`(clock.instant()).thenReturn(now.plusSeconds(539))
        assertEquals("test-ai-token", tokenProvider.find())
        assertEquals(1, server.aiTokenRequests.size)
        `when`(clock.instant()).thenReturn(now.plusSeconds(540))
        assertEquals("test-ai-token", tokenProvider.find())
        assertEquals(2, server.aiTokenRequests.size)

        val request = server.aiTokenRequests.first()
        assertEquals("application/json", request.contentType)
        assertEquals(setOf("oauth-2025-04-20", "oidc-federation-2026-04-01"), request.beta.toSet())
        val expected = mapOf(
            "grant_type" to "urn:ietf:params:oauth:grant-type:jwt-bearer",
            "assertion" to "test-identity-token",
            "federation_rule_id" to "test-rule",
            "organization_id" to "test-organization"
        )
        assertEquals(expected, JsonPath.read(request.body, "$"))
    }

    @Test
    fun `예상하지 못한 오류가 나도 글쓰기를 막지 않고 검사하지 못한 것으로 본다`() {
        val failed = CompletableFuture.failedFuture<CheckOutcome?>(IllegalStateException("비밀 이유"))
        val deadline = System.nanoTime() + Duration.ofSeconds(1).toNanos()

        assertNull(RunningCheck("AI 검사", failed, deadline).await())
    }

    private fun properties(blockEnabled: Boolean): ContentCheckProperties {
        val timeout = Duration.ofSeconds(5)
        val google = ContentCheckProperties.Google(false, server.googleUrl, server.tokenUrl, 5, timeout, timeout)
        val ai = ContentCheckProperties.Ai(
            enabled = true,
            blockEnabled = blockEnabled,
            url = server.aiUrl,
            model = "test",
            identityTokenUrl = server.identityTokenUrl,
            tokenUrl = server.aiTokenUrl,
            organizationId = "test-organization",
            federationRuleId = "test-rule",
            maxChecksPerDay = 1,
            maxChecksPerUserPerDay = 1,
            timeout = timeout
        )
        val link = ContentCheckProperties.Link(true, server.linkUrl, 3, 8, timeout)
        return ContentCheckProperties(
            maxUnitsPerUserPerDay = 5,
            wordRefreshInterval = Duration.ofMinutes(1),
            blockedContentRetention = Duration.ofDays(30),
            repeatedBlock = ContentCheckProperties.RepeatedBlock(5, Duration.ofDays(1), Duration.ofDays(1), 30),
            google = google,
            ai = ai,
            link = link
        )
    }

    private fun check(blockEnabled: Boolean): CheckOutcome? {
        val properties = properties(blockEnabled)
        val tokenProvider = AnthropicAccessTokenProvider(properties, Clock.systemUTC())
        val checker = AiTextChecker(properties, tokenProvider, ObjectMapper())
        val outcome = checker.start(AiCheckInput(subject = "뜨개질", reason = "따뜻해요")).await()
        checker.close()
        return outcome
    }
}
