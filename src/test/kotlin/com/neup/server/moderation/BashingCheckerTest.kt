package com.neup.server.moderation

import com.neup.server.moderation.FakeBashingServer.Companion.answer
import com.neup.server.moderation.FakeBashingServer.Companion.reply
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Duration
import kotlin.test.assertEquals

class BashingCheckerTest {

    private val server = FakeBashingServer()

    @AfterEach
    fun close() {
        server.close()
    }

    @Test
    fun `막기를 끄면 깎아내리는 말도 확인 목록에만 넣고, 켜면 막는다`() {
        server.respond = { it.answer("BLOCK") }

        assertEquals(CheckOutcome(CheckLevel.REVIEW, listOf("AI 최애 비난")), check(blockEnabled = false))
        assertEquals(CheckOutcome(CheckLevel.BLOCK, listOf("AI 최애 비난")), check(blockEnabled = true))
    }

    @Test
    fun `생각한 내용에 다른 답이 있어도 마지막 답만 읽는다`() {
        server.respond = {
            val content = """[{"type":"text","text":"BLOCK"},{"type":"text","text":"ALLOW"},{"type":"thinking","text":"BLOCK"}]"""
            it.reply(200, """{"content":$content,"stop_reason":"end_turn"}""")
        }

        assertEquals(CheckOutcome.PASS, check(blockEnabled = true))
    }

    private fun check(blockEnabled: Boolean): CheckOutcome? {
        val timeout = Duration.ofSeconds(5)
        val google = ContentCheckProperties.Google(false, server.googleUrl, server.tokenUrl, 5, timeout, timeout)
        val bashing = ContentCheckProperties.Bashing(true, blockEnabled, server.aiUrl, "test", 1, 1, timeout)
        val properties = ContentCheckProperties(5, Duration.ofMinutes(1), Duration.ofDays(30), google, bashing)
        val tokenProvider = GoogleAccessTokenProvider(properties, Clock.systemUTC())
        val checker = BashingChecker(properties, tokenProvider, ObjectMapper())
        val outcome = checker.start(BashingInput(subject = "뜨개질", reason = "따뜻해요")).await()
        checker.close()
        return outcome
    }
}
