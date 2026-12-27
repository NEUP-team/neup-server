package com.neup.server.moderation

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension::class)
@Import(TestcontainersConfiguration::class)
class GoogleCheckTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @BeforeEach
    fun reset() {
        requests.clear()
        respond = { it.reply(200, scores("Insult" to 0.1)) }
        jdbcTemplate.update("delete from google_check_usages")
        jdbcTemplate.update("delete from banned_words")
        jdbcTemplate.update("insert into banned_words (action, category, pattern) values ('BLOCK', '시험', '금지어')")
    }

    @Test
    fun `글자만 정해 둔 모델로 보내고 괜찮으면 올린다`() {
        val authorId = users.newAuthorId()

        users.createPost(authorId, postBody(subjectName = "뜨개질", reason = "따뜻해요")).andExpect { status { isCreated() } }

        assertEquals(0, flagCount(authorId))
        val request = requests.single()
        assertEquals("Bearer test-token", request.authorization)
        assertContains(request.body, "\"content\":\"뜨개질\\n따뜻해요\"")
        assertContains(request.body, "\"modelVersion\":\"MODEL_VERSION_1\"")
        assertContains(request.body, "\"languageCode\":\"ko\"")
        assertFalse(request.body.contains(authorId.toString()))
    }

    @Test
    fun `점수가 막는 기준 이상이면 막고 점수를 기록한다`() {
        val authorId = users.newAuthorId()
        respond = { it.reply(200, scores("Insult" to 0.7)) }

        users.createPost(authorId).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("CONTENT_NOT_ALLOWED") }
        }

        val reasons = jdbcTemplate.queryForObject(
            "select reasons from blocked_contents where user_id = ?",
            String::class.java,
            authorId
        )
        assertEquals("Google Insult 0.70", reasons)
    }

    @Test
    fun `점수가 애매하거나 마약 점수만 높으면 올리고 확인 목록에 넣는다`() {
        val authorId = users.newAuthorId()
        respond = { it.reply(200, scores("Insult" to 0.69, "Illicit Drugs" to 0.99)) }

        users.createPost(authorId).andExpect { status { isCreated() } }

        assertEquals(listOf("true Google Insult 0.69, Google Illicit Drugs 0.99"), flags(authorId))
    }

    @Test
    fun `금칙어로 막은 글은 Google에 보내지 않는다`() {
        users.createPost(users.newAuthorId(), postBody(reason = "금지어")).andExpect { status { isBadRequest() } }

        assertTrue(requests.isEmpty())
        assertEquals(0, googleUnits())
    }

    @Test
    fun `Google이 실패하거나 이상한 답을 주면 올리고 확인 목록에 넣으며 글 내용을 로그에 남기지 않는다`(output: CapturedOutput) {
        val failures = listOf<(HttpExchange) -> Unit>(
            { it.reply(500, "{}") },
            { it.reply(403, """{"error":"비밀 이유"}""") },
            { it.reply(200, "{}") },
            { it.reply(200, "이상한 답") },
            { it.close() }
        )

        failures.forEach { failure ->
            val authorId = users.newAuthorId()
            respond = failure
            users.createPost(authorId, postBody(reason = "로그에 없어야 할 글")).andExpect { status { isCreated() } }
            assertEquals(listOf("false Google 검사 못 함"), flags(authorId))
        }

        assertContains(output.all, "Google 텍스트 검사가 거절됨. status=403")
        assertFalse(output.all.contains("로그에 없어야 할 글"))
        assertFalse(output.all.contains("비밀 이유"))
        assertFalse(output.all.contains("test-token"))
    }

    @Test
    fun `Google이 답하지 않으면 정해 둔 시간만 기다리고 올린다`() {
        val authorId = users.newAuthorId()
        respond = {
            Thread.sleep(3_000)
            it.reply(200, scores("Insult" to 0.99))
        }
        val startedAt = System.nanoTime()

        users.createPost(authorId).andExpect { status { isCreated() } }

        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
        assertTrue(elapsedMillis < 2_500, "${elapsedMillis}ms")
        assertEquals(listOf("false Google 검사 못 함"), flags(authorId))
    }

    @Test
    fun `서버 전체 하루 한도를 넘으면 Google에 보내지 않고 금칙어만 검사한다`() {
        val authorId = users.newAuthorId()
        val threeUnits = postBody(reason = "가".repeat(200))
        users.createPost(authorId, threeUnits).andExpect { status { isCreated() } }
        users.createPost(authorId, threeUnits).andExpect { status { isCreated() } }
        users.createPost(authorId, threeUnits).andExpect { status { isCreated() } }
        users.createPost(authorId, postBody(reason = "금지어")).andExpect { status { isBadRequest() } }

        assertEquals(2, requests.size)
        assertEquals(6, googleUnits())
        assertEquals(listOf("false Google 검사 못 함"), flags(authorId))
    }

    private fun flags(authorId: Long): List<String?> = jdbcTemplate.queryForList(
        """
        select f.is_fully_checked || ' ' || f.reasons from flagged_contents f
        join posts p on p.id = f.post_id where p.author_id = ?
        """,
        String::class.java,
        authorId
    )

    private fun flagCount(authorId: Long): Int = flags(authorId).size

    private fun googleUnits(): Int =
        jdbcTemplate.queryForObject("select coalesce(sum(units), 0) from google_check_usages", Int::class.java) ?: 0

    private class ReceivedRequest(val authorization: String?, val body: String)

    companion object {
        private val requests = CopyOnWriteArrayList<ReceivedRequest>()

        @Volatile
        private var respond: (HttpExchange) -> Unit = {}

        private val executor = Executors.newCachedThreadPool()
        private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/token") { exchange ->
                val isAllowed = exchange.requestHeaders.getFirst("Metadata-Flavor") == "Google"
                exchange.reply(if (isAllowed) 200 else 403, """{"access_token":"test-token","expires_in":3599}""")
            }
            createContext("/check") { exchange ->
                val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
                requests += ReceivedRequest(exchange.requestHeaders.getFirst("Authorization"), body)
                respond(exchange)
            }
            executor = this@Companion.executor
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            val address = "http://127.0.0.1:${server.address.port}"
            registry.add("neup.content-check.google.enabled") { true }
            registry.add("neup.content-check.google.url") { "$address/check" }
            registry.add("neup.content-check.google.token-url") { "$address/token" }
            registry.add("neup.content-check.google.max-units-per-day") { 8 }
            registry.add("neup.content-check.google.read-timeout") { "1s" }
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.stop(0)
            executor.shutdownNow()
        }

        private fun scores(vararg values: Pair<String, Double>): String =
            values.joinToString(",", """{"moderationCategories":[""", "]}") { (name, confidence) ->
                """{"name":"$name","confidence":$confidence}"""
            }

        private fun HttpExchange.reply(status: Int, body: String) {
            val bytes = body.toByteArray()
            responseHeaders.add("Content-Type", "application/json")
            sendResponseHeaders(status, bytes.size.toLong())
            responseBody.use { it.write(bytes) }
        }
    }
}
