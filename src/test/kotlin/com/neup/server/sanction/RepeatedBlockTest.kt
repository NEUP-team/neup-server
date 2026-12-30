package com.neup.server.sanction

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.common.ErrorCode
import com.neup.server.moderation.CheckTarget
import com.neup.server.moderation.ContentCheckStore
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.reaction.ReactionTestActions
import com.neup.server.user.UserService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.request
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class RepeatedBlockTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val contentCheckStore: ContentCheckStore,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @BeforeEach
    fun insertBannedWords() {
        jdbcTemplate.update("delete from banned_words")
        jdbcTemplate.update("insert into banned_words (action, category, pattern) values ('BLOCK', '시험', '금지어')")
    }

    @Test
    fun `글과 댓글을 합쳐 5번 막히면 24시간 동안 쓰기만 정지하고 다른 사람은 그대로다`() {
        val userId = users.newAuthorId()
        val myPostId = actions.createPostId(userId)
        val otherId = users.newAuthorId()
        val otherPostId = actions.createPostId(otherId)
        repeat(2) { users.createPost(userId, BLOCKED_POST).andExpectError(ErrorCode.CONTENT_NOT_ALLOWED) }
        send(HttpMethod.PUT, "/api/v1/posts/$myPostId", userId, BLOCKED_POST)
            .andExpectError(ErrorCode.CONTENT_NOT_ALLOWED)
        createComment(otherPostId, userId, "금지어").andExpectError(ErrorCode.CONTENT_NOT_ALLOWED)
        createComment(otherPostId, userId, "괜찮은 댓글").andExpect { status { isCreated() } }
        assertNull(suspendedUntil(userId))

        createComment(otherPostId, userId, "금지어").andExpectError(ErrorCode.CONTENT_NOT_ALLOWED)

        users.createPost(userId).andExpectError(ErrorCode.WRITE_SUSPENDED)
        send(HttpMethod.PUT, "/api/v1/posts/$myPostId", userId, postBody()).andExpectError(ErrorCode.WRITE_SUSPENDED)
        createComment(otherPostId, userId, "댓글").andExpectError(ErrorCode.WRITE_SUSPENDED)
        send(HttpMethod.PATCH, "/api/v1/users/me", userId, """{"nickname":"새닉네임"}""")
            .andExpectError(ErrorCode.WRITE_SUSPENDED)
        val until = assertNotNull(suspendedUntil(userId))
        assertTrue(Duration.between(Instant.now(), until) in Duration.ofHours(24).minusMinutes(1)..Duration.ofHours(24))
        getSanction(userId).andExpect {
            jsonPath("$.writeSuspensionReason") { value("REPEATED_BLOCK") }
            jsonPath("$.violatedRule") { value(null) }
        }
        actions.sendThanks(otherPostId, userId).andExpect { status { isOk() } }
        send(HttpMethod.DELETE, "/api/v1/posts/$myPostId", userId).andExpect { status { isNoContent() } }
        assertEquals(0, count("user_sanctions where user_id = $userId"))
        users.createPost(otherId).andExpect { status { isCreated() } }
    }

    @Test
    fun `24시간이 지나면 저절로 풀리고 다시 5번 막혀야 또 정지한다`() {
        val userId = users.newAuthorId()
        block(userId, 5)
        users.createPost(userId).andExpectError(ErrorCode.WRITE_SUSPENDED)

        passTime(userId, "24 hours")

        getSanction(userId).andExpect {
            status { isOk() }
            jsonPath("$.writeSuspendedUntil") { value(null) }
            jsonPath("$.writeSuspensionReason") { value(null) }
        }
        users.createPost(userId).andExpect { status { isCreated() } }
        block(userId, 4)
        assertNull(suspendedUntil(userId))
        block(userId, 1)
        assertNotNull(suspendedUntil(userId))
    }

    @Test
    fun `24시간이 지난 것과 닉네임이 막힌 것은 세지 않는다`() {
        val userId = users.newAuthorId()
        block(userId, 4)
        passTime(userId, "24 hours")

        block(userId, 4)
        repeat(3) {
            send(HttpMethod.PATCH, "/api/v1/users/me", userId, """{"nickname":"금지어_1"}""")
                .andExpectError(ErrorCode.CONTENT_NOT_ALLOWED)
        }

        assertNull(suspendedUntil(userId))
        assertEquals(8, totalCount(userId))
        assertEquals(11, count("blocked_contents where user_id = $userId"))
    }

    @Test
    fun `운영자가 먼저 풀어 주면 한 번 더 막혔다고 바로 다시 정지하지 않는다`() {
        val userId = users.newAuthorId()
        block(userId, 5)

        jdbcTemplate.update("update blocked_content_counts set write_suspended_until = null where user_id = ?", userId)

        users.createPost(userId).andExpect { status { isCreated() } }
        block(userId, 4)
        assertNull(suspendedUntil(userId))
        block(userId, 1)
        assertNotNull(suspendedUntil(userId))
    }

    @Test
    fun `정지되기 전에 검사를 시작한 글이 뒤늦게 막혀도 정지 시간이 늘지 않는다`() {
        val userId = users.newAuthorId()
        block(userId, 5)
        val until = suspendedUntil(userId)

        block(userId, 6)

        assertEquals(until, suspendedUntil(userId))
    }

    @Test
    fun `동시에 막혀도 빠뜨리지 않고 센다`() {
        val userId = users.newUserId()
        val executor = Executors.newFixedThreadPool(5)

        executor.invokeAll(List(5) { Callable { block(userId, 1) } }).forEach { it.get() }
        executor.shutdown()

        assertEquals(5, totalCount(userId))
        assertNotNull(suspendedUntil(userId))
    }

    @Test
    fun `글을 내려 받은 정지와 겹치면 더 늦게 풀리는 것을 알리고 서로 덮어쓰지 않는다`() {
        val userId = users.newAuthorId()
        repeat(2) { remove(actions.createPostId(userId)) }
        block(userId, 5)

        getSanction(userId).andExpect {
            jsonPath("$.writeSuspensionReason") { value("CONTENT_REMOVED") }
            jsonPath("$.violatedRule") { value("SPAM") }
        }

        jdbcTemplate.update(
            "update user_sanctions set write_suspended_until = now() + interval '1 hour' where user_id = ?",
            userId
        )
        getSanction(userId).andExpect {
            jsonPath("$.writeSuspensionReason") { value("REPEATED_BLOCK") }
            jsonPath("$.violatedRule") { value(null) }
        }

        jdbcTemplate.update("update user_violations set canceled_at = now() where user_id = ?", userId)
        users.createPost(userId).andExpectError(ErrorCode.WRITE_SUSPENDED)
    }

    @Test
    fun `모두 30번 막히면 확인 목록에 넣고 자동으로 이용 정지하지 않는다`() {
        val userId = users.newAuthorId()
        block(userId, 1)
        setTotalCount(userId, 28)

        block(userId, 1)
        assertEquals(0, count("flagged_users where user_id = $userId"))
        block(userId, 1)
        assertEquals("WAITING 30", flag(userId))
        val createdAt = flagCreatedAt(userId)
        block(userId, 1)

        assertEquals("WAITING 31", flag(userId))
        assertEquals(createdAt, flagCreatedAt(userId))
        getSanction(userId).andExpect { status { isOk() } }
        assertEquals(0, count("user_sanctions where user_id = $userId"))
    }

    @Test
    fun `그대로 두기로 한 사람은 30번 더 막혀야 다시 확인 전으로 돌아간다`() {
        val userId = newFlaggedUserId()
        decide(userId, "status = 'KEPT', violated_rule = 'SPAM'")
        assertEquals(1, count("flagged_users where user_id = $userId and decided_at is not null and violated_rule is null"))

        setTotalCount(userId, 58)
        block(userId, 1)
        assertEquals("KEPT 30", flag(userId))
        block(userId, 1)

        assertEquals("WAITING 60", flag(userId))
        assertEquals(1, count("flagged_users where user_id = $userId and decided_at is null"))
    }

    @Test
    fun `운영자가 규칙을 골라 이용 정지하고, 규칙을 고치거나 다시 풀 수 있다`() {
        val userId = newFlaggedUserId()

        assertFailsWith<DataAccessException> { decide(userId, "status = 'BANNED'") }
        assertFailsWith<DataAccessException> { decide(userId, "status = 'BANNED', violated_rule = 'UNKNOWN'") }
        users.createPost(userId).andExpect { status { isCreated() } }

        decide(userId, "status = 'BANNED', violated_rule = 'SPAM'")
        users.createPost(userId).andExpectError(ErrorCode.ACCOUNT_SUSPENDED)
        getSanction(userId).andExpectError(ErrorCode.ACCOUNT_SUSPENDED)
        assertEquals("3 SPAM", sanction(userId))
        decide(userId, "violated_rule = 'ABUSE'")
        assertEquals("3 ABUSE", sanction(userId))
        block(userId, 1)
        assertEquals("BANNED 30", flag(userId))

        decide(userId, "status = 'KEPT'")
        assertEquals("0 -", sanction(userId))
        users.createPost(userId).andExpect { status { isCreated() } }
    }

    @Test
    fun `코드의 모든 규칙으로 이용 정지할 수 있다`() {
        val userId = newFlaggedUserId()

        ViolatedRule.entries.forEach { rule ->
            decide(userId, "status = 'BANNED', violated_rule = '$rule'")
            assertEquals("3 $rule", sanction(userId))
        }
    }

    @Test
    fun `이용 정지는 글을 내린 단계와 따로 남고, 줄을 지우면 그 단계로 돌아간다`() {
        val userId = newFlaggedUserId()
        remove(actions.createPostId(userId))
        val postId = actions.createPostId(userId)
        decide(userId, "status = 'BANNED', violated_rule = 'ABUSE'")

        remove(postId, violatedRule = "SEXUAL")
        assertEquals("3 ABUSE", sanction(userId))
        jdbcTemplate.update("update hidden_contents set status = 'RESTORED' where post_id = ?", postId)
        assertEquals("3 ABUSE", sanction(userId))

        jdbcTemplate.update("delete from flagged_users where user_id = ?", userId)
        assertEquals("1 SPAM", sanction(userId))
    }

    @Test
    fun `글을 내려 먼저 이용 정지됐으면 그때의 규칙을 그대로 알린다`() {
        val userId = newFlaggedUserId()
        remove(actions.createPostId(userId), violatedRule = "ILLEGAL")

        decide(userId, "status = 'BANNED', violated_rule = 'ABUSE'")

        assertEquals("3 ILLEGAL", sanction(userId))
    }

    @Test
    fun `계정이 완전히 지워지면 횟수와 확인 목록도 함께 지운다`() {
        val userId = newFlaggedUserId()
        decide(userId, "status = 'BANNED', violated_rule = 'SPAM'")

        jdbcTemplate.update("delete from users where id = ?", userId)

        listOf("blocked_content_counts", "flagged_users", "user_sanctions").forEach { table ->
            assertEquals(0, count("$table where user_id = $userId"))
        }
    }

    private fun newFlaggedUserId(): Long {
        val userId = users.newAuthorId()
        block(userId, 1)
        setTotalCount(userId, 29)
        block(userId, 1)
        assertEquals("WAITING 30", flag(userId))
        return userId
    }

    private fun block(userId: Long, times: Int) =
        repeat(times) { contentCheckStore.saveBlocked(userId, CheckTarget.POST, listOf("시험"), "내용") }

    private fun passTime(userId: Long, age: String) {
        jdbcTemplate.update(
            "update blocked_contents set created_at = created_at - cast(? as interval) where user_id = ?",
            age,
            userId
        )
        jdbcTemplate.update(
            """
            update blocked_content_counts
            set write_suspended_at = write_suspended_at - cast(? as interval),
                write_suspended_until = write_suspended_until - cast(? as interval)
            where user_id = ?
            """,
            age,
            age,
            userId
        )
    }

    private fun setTotalCount(userId: Long, totalCount: Int) {
        jdbcTemplate.update("update blocked_content_counts set total_count = ? where user_id = ?", totalCount, userId)
    }

    private fun totalCount(userId: Long): Int? =
        jdbcTemplate.queryForObject(
            "select total_count from blocked_content_counts where user_id = ?",
            Int::class.java,
            userId
        )

    private fun remove(postId: Long, violatedRule: String = "SPAM") {
        jdbcTemplate.update(
            "insert into hidden_contents (target_type, post_id, status, violated_rule) values ('POST', ?, 'REMOVED', ?)",
            postId,
            violatedRule
        )
    }

    private fun decide(userId: Long, assignment: String) =
        assertEquals(1, jdbcTemplate.update("update flagged_users set $assignment where user_id = ?", userId))

    private fun flag(userId: Long): String? = textOf("status || ' ' || blocked_count from flagged_users", userId)

    private fun flagCreatedAt(userId: Long): String? = textOf("created_at::text from flagged_users", userId)

    private fun sanction(userId: Long): String? =
        textOf("level || ' ' || coalesce(violated_rule, '-') from user_sanctions", userId)

    private fun textOf(selection: String, userId: Long): String? =
        jdbcTemplate.queryForObject("select $selection where user_id = ?", String::class.java, userId)

    private fun count(from: String): Int? =
        jdbcTemplate.queryForObject("select count(*) from $from", Int::class.java)

    private fun suspendedUntil(userId: Long): Instant? {
        val body = getSanction(userId).andExpect { status { isOk() } }.andReturn().response.contentAsString
        return JsonPath.read<String?>(body, "$.writeSuspendedUntil")?.let { Instant.parse(it) }
    }

    private fun getSanction(userId: Long): ResultActionsDsl =
        mockMvc.get("/api/v1/users/me/sanction") { users.bearer(this, userId) }

    private fun createComment(postId: Long, userId: Long, text: String): ResultActionsDsl =
        send(HttpMethod.POST, "/api/v1/posts/$postId/comments", userId, """{"content":"$text"}""")

    private fun send(method: HttpMethod, path: String, userId: Long, body: String? = null): ResultActionsDsl =
        mockMvc.request(method, path) {
            users.bearer(this, userId)
            if (body != null) {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }
        }

    private fun ResultActionsDsl.andExpectError(errorCode: ErrorCode) = andExpect {
        status { isEqualTo(errorCode.status.value()) }
        jsonPath("$.code") { value(errorCode.name) }
    }

    companion object {
        private val BLOCKED_POST = postBody(reason = "금지어")
    }
}
