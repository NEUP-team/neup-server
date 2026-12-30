package com.neup.server.moderation

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.moderation.FakeAiServer.Companion.reply
import com.neup.server.moderation.FakeAiServer.Companion.threat
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.guide
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import com.sun.net.httpserver.HttpExchange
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
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension::class)
@Import(TestcontainersConfiguration::class)
class LinkCheckTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val contentCheckStore: ContentCheckStore,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @BeforeEach
    fun reset() {
        server.respondLink = { it.reply(200, "{}") }
        server.linkRequests.clear()
        jdbcTemplate.update("delete from link_check_usages")
        jdbcTemplate.update("delete from banned_words")
        jdbcTemplate.update(
            "insert into banned_words (action, category, pattern) values ('BLOCK', '시험', '금지어'), ('REVIEW', '시험', '애매어')"
        )
    }

    @Test
    fun `겹치지 않는 주소를 하나씩 그대로 물어보고 괜찮으면 올린다`() {
        val authorId = users.newAuthorId()
        val address = "https://example.com/뜨개?a=1&uri=b%20c+d"

        createPost(authorId, "$address#비밀", "http://example.com/x", "http://example.com/x")
            .andExpect { status { isCreated() } }

        assertEquals(setOf(address, "http://example.com/x"), server.linkRequests.map { it.address }.toSet())
        assertEquals(2, server.linkRequests.size)
        server.linkRequests.forEach { request ->
            assertEquals("GET", request.method)
            assertEquals("Bearer test-token", request.authorization)
            assertEquals(
                listOf("MALWARE", "SOCIAL_ENGINEERING", "UNWANTED_SOFTWARE"),
                request.valuesOf("threatTypes")
            )
        }
        assertEquals(emptyList(), flags(authorId))
        assertEquals(2, userLinks(authorId))
        assertEquals(2, totalLinks())
    }

    @Test
    fun `하나라도 위험하면 다른 주소를 검사하지 못했어도 저장하지 않고 어느 주소인지 알리지 않는다`() {
        val authorId = users.newAuthorId()
        server.respondLink = {
            if ("bad" in it.requestURI.query) it.threat("MALWARE", "SOCIAL_ENGINEERING") else it.reply(500, "{}")
        }

        createPost(authorId, "https://example.com/ok", "https://bad.example/x").andExpectNotAllowed()

        assertEquals(0, count("select count(*) from posts where author_id = ?", authorId))
        val sql = "select reasons || ' / ' || content from blocked_contents where user_id = ?"
        assertEquals(
            "위험한 링크 의심 MALWARE, 위험한 링크 의심 SOCIAL_ENGINEERING / " +
                "뜨개질\n빠진 이유\n제목\n제목\nhttps://example.com/ok\nhttps://bad.example/x",
            jdbcTemplate.queryForObject(sql, String::class.java, authorId)
        )
        assertEquals(0, count("select count(*) from user_violations where user_id = ?", authorId))
    }

    @Test
    fun `고칠 때는 새로 넣은 주소만 검사하고 위험하면 원래 글을 그대로 둔다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, "https://example.com/a")
        server.linkRequests.clear()

        editPost(postId, authorId, bodyOf("https://example.com/a", category = "\"GOODS\"")).andExpect { status { isOk() } }
        editPost(postId, authorId, bodyOf("https://example.com/a", reason = "바꾼 이유")).andExpect { status { isOk() } }
        editPost(postId, authorId, bodyOf(reason = "바꾼 이유")).andExpect { status { isOk() } }
        assertTrue(server.linkRequests.isEmpty())

        editPost(postId, authorId, bodyOf("https://example.com/a")).andExpect { status { isOk() } }
        server.linkRequests.clear()
        server.respondLink = { it.threat("SOCIAL_ENGINEERING") }
        val sameTexts = bodyOf("https://bad.example/1")
        editPost(postId, authorId, sameTexts).andExpectNotAllowed()
        val otherTexts = bodyOf("https://example.com/a", "https://bad.example/2", reason = "또 바꾼 이유")
        editPost(postId, authorId, otherTexts).andExpectNotAllowed()

        assertEquals(listOf("https://bad.example/1", "https://bad.example/2"), server.linkRequests.map { it.address })
        assertEquals(
            listOf<String?>("https://example.com/a"),
            jdbcTemplate.queryForList("select url from post_guides where post_id = ?", String::class.java, postId)
        )
    }

    @Test
    fun `남의 글을 고치려 하거나 금칙어로 막힌 글의 주소는 물어보지 않는다`() {
        val postId = createPostId(users.newAuthorId(), "https://example.com/a")
        server.linkRequests.clear()
        val otherId = users.newAuthorId()

        editPost(postId, otherId, bodyOf("https://example.com/b")).andExpect { status { isForbidden() } }
        users.createPost(otherId, bodyOf("https://example.com/b", reason = "금지어")).andExpectNotAllowed()

        assertTrue(server.linkRequests.isEmpty())
        assertEquals(1, totalLinks())
    }

    @Test
    fun `주소가 없는 글과 댓글은 물어보지도 세지도 않는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        createComment(postId, authorId, "node 3.5 좋아요. 정말...좋아요").andExpect { status { isCreated() } }

        assertTrue(server.linkRequests.isEmpty())
        assertEquals(0, userLinks(authorId))
        assertEquals(emptyList(), flags(authorId))
    }

    @Test
    fun `글과 댓글에 적은 주소도 검사해 위험하면 막는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        server.respondLink = { if ("bad" in it.requestURI.query) it.threat("MALWARE") else it.reply(200, "{}") }

        createComment(postId, authorId, "https://example.com 좋아요").andExpect { status { isCreated() } }
        createComment(postId, authorId, "bad.example/x에서 봐요").andExpectNotAllowed()
        users.createPost(authorId, bodyOf("https://example.com", reason = "https://bad.example")).andExpectNotAllowed()
        editPost(postId, authorId, bodyOf(reason = "bad.example")).andExpectNotAllowed()

        assertEquals(
            listOf("https://example.com", "http://bad.example/x", "http://bad.example"),
            server.linkRequests.map { it.address }.filterNot { it == "https://bad.example" }.distinct()
        )
        assertEquals(5, userLinks(authorId))
        assertEquals(3, count("select count(*) from blocked_contents where user_id = ?", authorId))
    }

    @Test
    fun `주소가 너무 많으면 입문 자료부터 여덟 개만 검사하고 확인 목록에 넣는다`() {
        val reason = (1..8).joinToString(" ") { "a$it.example" }
        val exactId = users.newAuthorId()
        users.createPost(exactId, bodyOf(reason = reason)).andExpect { status { isCreated() } }
        assertEquals(emptyList(), flags(exactId))
        server.linkRequests.clear()
        val authorId = users.newAuthorId()

        users.createPost(authorId, bodyOf("https://example.com/1", reason = reason)).andExpect { status { isCreated() } }

        val expected = listOf("https://example.com/1") + (1..7).map { "http://a$it.example" }
        assertEquals(expected.toSet(), server.linkRequests.map { it.address }.toSet())
        assertEquals(8, server.linkRequests.size)
        assertEquals(8, userLinks(authorId))
        assertEquals(16, totalLinks())
        assertEquals(listOf("false 링크가 많아 모두 검사하지 못함"), flags(authorId))
    }

    @Test
    fun `실패하거나 이상한 답이면 올리고 확인 목록에 넣으며 주소를 로그에 남기지 않는다`(output: CapturedOutput) {
        val failures = listOf<(HttpExchange) -> Unit>(
            { it.reply(500, "{}") },
            { it.reply(400, "{}") },
            { it.reply(429, "{}") },
            { it.reply(403, """{"error":"비밀 이유"}""") },
            { it.reply(200, "이상한 답") },
            { it.reply(200, "") },
            { it.reply(200, """{"threat":{}}""") },
            { it.threat() },
            { it.close() }
        )

        failures.forEach { failure ->
            val authorId = users.newAuthorId()
            jdbcTemplate.update("delete from link_check_usages")
            server.respondLink = failure
            createPost(authorId, "https://secret-address.example").andExpect { status { isCreated() } }
            assertEquals(listOf("false 링크 검사 못 함"), flags(authorId))
            val sql = """
                select count(*) from flagged_contents f join posts p on p.id = f.post_id
                where p.author_id = ? and f.content_snapshot like '%https://secret-address.example'
            """
            assertEquals(1, count(sql, authorId))
        }

        assertContains(output.all, "링크 검사가 거절됨. status=403")
        assertContains(output.all, "링크 검사를 하지 못함. status=400")
        assertFalse(output.all.contains("거절됨. status=400"))
        assertFalse(output.all.contains("거절됨. status=429"))
        assertFalse(output.all.contains("secret-address"))
        assertFalse(output.all.contains("비밀 이유"))
        assertFalse(output.all.contains("test-token"))
    }

    @Test
    fun `토큰이 거절되면 다음 검사에서 새로 받는다`() {
        val authorId = users.newAuthorId()
        createPost(authorId, "https://example.com/1")
        val tokenRequestsBefore = server.tokenRequests.get()

        createPost(authorId, "https://example.com/2")
        assertEquals(tokenRequestsBefore, server.tokenRequests.get())
        server.respondLink = { it.reply(401, "{}") }
        createPost(authorId, "https://example.com/3")
        server.respondLink = { it.reply(200, "{}") }
        createPost(authorId, "https://example.com/4")

        assertEquals(tokenRequestsBefore + 1, server.tokenRequests.get())
        assertEquals(listOf("false 링크 검사 못 함"), flags(authorId))
    }

    @Test
    fun `답이 없으면 주소가 여러 개여도 정해 둔 시간만 기다리고 올린다`() {
        val authorId = users.newAuthorId()
        server.respondLink = {
            Thread.sleep(3_000)
            it.threat("MALWARE")
        }
        val startedAt = System.nanoTime()

        createPost(authorId, "https://example.com/1", "https://example.com/2", "https://example.com/3")
            .andExpect { status { isCreated() } }

        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
        assertTrue(elapsedMillis in 900..2_000, "${elapsedMillis}ms")
        assertEquals(listOf("false 링크 검사 못 함"), flags(authorId))
    }

    @Test
    fun `주소 여러 개를 동시에 물어본다`() {
        val authorId = users.newAuthorId()
        // 세 요청이 서로 도착하기를 기다리므로, 차례로 보내면 모두 답하지 못합니다.
        val allArrived = CyclicBarrier(3)
        server.respondLink = {
            allArrived.await(900, TimeUnit.MILLISECONDS)
            it.reply(200, "{}")
        }

        createPost(authorId, "https://example.com/1", "https://example.com/2", "https://example.com/3")
            .andExpect { status { isCreated() } }

        assertEquals(emptyList(), flags(authorId))
    }

    @Test
    fun `한 사람의 하루 한도를 넘으면 429로 막고 다음 날 다시 되며 다른 사람은 그대로 된다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, "https://example.com/1", "https://example.com/2", "https://example.com/3")
        jdbcTemplate.update("update link_check_user_usages set links = 7 where user_id = ?", authorId)
        server.linkRequests.clear()

        createPost(authorId, "https://example.com/4", "https://example.com/5").andExpectDailyLimit()
        editPost(postId, authorId, bodyOf("https://example.com/4", "https://example.com/5")).andExpectDailyLimit()
        assertTrue(server.linkRequests.isEmpty())
        assertEquals(7, userLinks(authorId))

        createPost(authorId, "https://example.com/4").andExpect { status { isCreated() } }
        createPost(authorId, "https://example.com/5").andExpectDailyLimit()
        createPost(authorId).andExpect { status { isCreated() } }
        createPost(users.newAuthorId(), "https://example.com/5").andExpect { status { isCreated() } }

        jdbcTemplate.update("update link_check_user_usages set used_on = used_on - 1 where user_id = ?", authorId)
        createPost(authorId, "https://example.com/5").andExpect { status { isCreated() } }
    }

    @Test
    fun `동시에 보내도 서버 전체의 하루 한도를 넘지 않고, 넘으면 물어보지 않고 확인 목록에 넣는다`() {
        val executor = Executors.newFixedThreadPool(8)
        val results = executor.invokeAll(List(30) { Callable { contentCheckStore.tryUseLinks(3) } }).map { it.get() }
        executor.shutdown()
        assertEquals(8, results.count { it })
        assertEquals(24, totalLinks())
        val authorId = users.newAuthorId()

        createPost(authorId, "https://example.com/1").andExpect { status { isCreated() } }

        assertTrue(server.linkRequests.isEmpty())
        assertEquals(24, totalLinks())
        assertEquals(listOf("false 링크 검사 한도 넘음"), flags(authorId))
    }

    @Test
    fun `확인하기 전에 글자나 링크를 고쳐 다시 걸려도 앞 이유가 남는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, reason = "애매어 하나")
        server.respondLink = { it.reply(500, "{}") }

        editPost(postId, authorId, bodyOf("https://example.com/1", reason = "애매어 하나")).andExpect { status { isOk() } }
        assertEquals(listOf("false 금칙어 시험, 링크 검사 못 함"), flags(authorId))
        editPost(postId, authorId, bodyOf("https://example.com/2", reason = "애매어 하나")).andExpect { status { isOk() } }
        assertEquals(listOf("false 링크 검사 못 함, 금칙어 시험"), flags(authorId))
        editPost(postId, authorId, bodyOf("https://example.com/2", reason = "애매어 둘")).andExpect { status { isOk() } }
        assertEquals(listOf("false 금칙어 시험, 링크 검사 못 함"), flags(authorId))

        jdbcTemplate.update("update flagged_contents set status = 'KEPT' where post_id = ?", postId)
        editPost(postId, authorId, bodyOf("https://example.com/2", reason = "애매어 셋")).andExpect { status { isOk() } }
        assertEquals(listOf("true 금칙어 시험"), flags(authorId))
    }

    private fun bodyOf(vararg links: String, reason: String = "빠진 이유", category: String = "\"HOBBY\""): String =
        postBody(category = category, reason = reason, guides = links.joinToString(",", "[", "]") { guide(url = it) })

    private fun createPost(authorId: Long, vararg links: String): ResultActionsDsl =
        users.createPost(authorId, bodyOf(*links))

    private fun createPostId(authorId: Long, vararg links: String, reason: String = "빠진 이유"): Long {
        val response = users.createPost(authorId, bodyOf(*links, reason = reason)).andReturn().response
        return JsonPath.read<Number>(response.contentAsString, "$.id").toLong()
    }

    private fun createComment(postId: Long, userId: Long, text: String): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"content":"$text"}"""
        }

    private fun editPost(postId: Long, userId: Long, body: String): ResultActionsDsl =
        mockMvc.put("/api/v1/posts/$postId") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun ResultActionsDsl.andExpectNotAllowed() = andExpect {
        status { isBadRequest() }
        content { json("""{"code":"CONTENT_NOT_ALLOWED","message":"올릴 수 없는 내용이 있습니다."}""") }
        jsonPath("$.length()") { value(2) }
    }

    private fun ResultActionsDsl.andExpectDailyLimit() = andExpect {
        status { isTooManyRequests() }
        jsonPath("$.code") { value("DAILY_LIMIT_EXCEEDED") }
    }

    private fun flags(userId: Long): List<String?> = jdbcTemplate.queryForList(
        """
        select f.is_fully_checked || ' ' || f.reasons from flagged_contents f
        join posts p on p.id = f.post_id where p.author_id = ?
        """,
        String::class.java,
        userId
    )

    private fun userLinks(userId: Long): Int =
        count("select coalesce(sum(links), 0) from link_check_user_usages where user_id = ?", userId)

    private fun totalLinks(): Int = count("select coalesce(sum(links), 0) from link_check_usages")

    private fun count(sql: String, vararg args: Any): Int =
        jdbcTemplate.queryForObject(sql, Int::class.java, *args) ?: 0

    companion object {
        private val server = FakeAiServer()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("neup.content-check.google.token-url") { server.tokenUrl }
            registry.add("neup.content-check.link.enabled") { true }
            registry.add("neup.content-check.link.url") { server.linkUrl }
            registry.add("neup.content-check.link.max-links-per-day") { 24 }
            registry.add("neup.content-check.link.max-links-per-user-per-day") { 8 }
            registry.add("neup.content-check.link.timeout") { "1s" }
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.close()
        }
    }
}
