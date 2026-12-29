package com.neup.server.thanks

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.sql.Timestamp
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetMyThanksTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내가 보낸 글만 최근에 보낸 순서로 주고 nextCursor로 다음 페이지를 이어 준다`() {
        val myId = users.newAuthorId()
        val (firstPostId, secondPostId, thirdPostId) = createPostIds(3)
        sendThanks(secondPostId, myId)
        sendThanks(thirdPostId, myId)
        sendThanks(firstPostId, myId)
        val othersPostId = createPostIds(1).first()
        sendThanks(othersPostId, users.newAuthorId())

        val firstPage = getMyPage(myId, "size=2")
        assertEquals(listOf(firstPostId, thirdPostId), ids(firstPage))
        val lastPage = getMyPage(myId, "cursor=${nextCursor(firstPage)}&size=2")
        assertEquals(listOf(secondPostId), ids(lastPage))
        assertNull(nextCursor(lastPage))
    }

    @Test
    fun `보낸 수가 size와 같으면 다음 페이지가 없다`() {
        val myId = users.newAuthorId()
        createPostIds(2).forEach { sendThanks(it, myId) }

        val page = getMyPage(myId, "size=2")

        assertEquals(2, ids(page).size)
        assertNull(nextCursor(page))
    }

    @Test
    fun `같은 시각에 보낸 글도 빠지거나 겹치지 않고 이어 준다`() {
        val myId = users.newAuthorId()
        val postIds = createPostIds(5)
        val sameTime = Instant.parse("2026-12-01T00:00:00.123456Z")
        val justBefore = sameTime.minusNanos(1_000)
        postIds.take(3).forEach { insertThanks(it, myId, sameTime) }
        postIds.drop(3).forEach { insertThanks(it, myId, justBefore) }

        val received = mutableListOf<Long>()
        var cursor: String? = null
        do {
            val page = getMyPage(myId, if (cursor == null) "size=1" else "cursor=$cursor&size=1")
            received += ids(page)
            cursor = nextCursor(page)
        } while (cursor != null && received.size < 10)

        assertEquals(postIds.take(3).reversed() + postIds.drop(3).reversed(), received)
    }

    @Test
    fun `다시 보내도 순서는 그대로고 취소하면 빠지고 취소했다가 보내면 맨 위로 온다`() {
        val myId = users.newAuthorId()
        val (firstPostId, secondPostId) = createPostIds(2)
        sendThanks(firstPostId, myId)
        sendThanks(secondPostId, myId)

        sendThanks(firstPostId, myId)
        assertEquals(listOf(secondPostId, firstPostId), ids(getMyPage(myId, "")))

        mockMvc.delete("/api/v1/posts/$firstPostId/thanks") { users.bearer(this, myId) }.andExpect { status { isOk() } }
        assertEquals(listOf(secondPostId), ids(getMyPage(myId, "")))

        sendThanks(firstPostId, myId)
        assertEquals(listOf(firstPostId, secondPostId), ids(getMyPage(myId, "")))
    }

    @Test
    fun `이어 보는 사이에 마지막으로 본 글을 취소해도 다음 페이지가 이어진다`() {
        val myId = users.newAuthorId()
        val (firstPostId, secondPostId, thirdPostId) = createPostIds(3)
        listOf(firstPostId, secondPostId, thirdPostId).forEach { sendThanks(it, myId) }
        val firstPage = getMyPage(myId, "size=2")

        mockMvc.delete("/api/v1/posts/$secondPostId/thanks") { users.bearer(this, myId) }.andExpect { status { isOk() } }

        assertEquals(listOf(firstPostId), ids(getMyPage(myId, "cursor=${nextCursor(firstPage)}&size=2")))
    }

    @Test
    fun `지운 글과 숨긴 글과 탈퇴한 사람의 글은 목록과 전체 개수에서 빠지고 남은 글로 페이지를 채운다`() {
        val myId = users.newAuthorId()
        val leaverId = users.newAuthorId()
        val leaverPostId = createPostId(leaverId)
        val (oldPostId, deletedPostId, hiddenPostId, newPostId) = createPostIds(4)
        listOf(oldPostId, deletedPostId, hiddenPostId, leaverPostId, newPostId).forEach { sendThanks(it, myId) }

        jdbcTemplate.update("update posts set deleted_at = now() where id = ?", deletedPostId)
        jdbcTemplate.update("update posts set hidden_at = now() where id = ?", hiddenPostId)
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, leaverId) }.andExpect { status { isNoContent() } }

        val page = getMyPage(myId, "size=2")
        assertEquals(listOf(newPostId, oldPostId), ids(page))
        assertNull(nextCursor(page))
        assertEquals(2, getThankedPostCount(myId))

        jdbcTemplate.update("update posts set hidden_at = null where id = ?", hiddenPostId)
        assertEquals(listOf(newPostId, hiddenPostId, oldPostId), ids(getMyPage(myId, "")))
        assertEquals(3, getThankedPostCount(myId))
    }

    @Test
    fun `항목은 구경하기 목록과 같은 형태이고 소개한 사람이 들어 있다`() {
        val myId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        sendThanks(postId, myId)

        mockMvc.get("/api/v1/users/me/thanks") { users.bearer(this, myId) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(postId) }
            jsonPath("$.items[0].author.id") { value(authorId) }
            jsonPath("$.items[0].author.nickname") { isString() }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].category") { value("HOBBY") }
            jsonPath("$.items[0].thanksCount") { value(1) }
            jsonPath("$.items[0].isThanked") { value(true) }
            jsonPath("$.items[0].guides") { doesNotExist() }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `보낸 글이 없으면 빈 목록을 준다`() {
        mockMvc.get("/api/v1/users/me/thanks") { users.bearer(this, users.newUserId()) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(0) }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `size를 빼면 20개까지 주고 50개까지 고를 수 있다`() {
        val myId = users.newAuthorId()
        createPostIds(21).forEach { insertThanks(it, myId, Instant.now()) }

        assertEquals(20, ids(getMyPage(myId, "")).size)
        assertEquals(21, ids(getMyPage(myId, "size=50")).size)
    }

    @Test
    fun `잘못된 쿼리는 400으로 응답한다`() {
        val myId = users.newAuthorId()
        val tooLong = "9".repeat(30)
        val invalidCursors = listOf(
            "", "abc", "1", "0_1", "1_0", "-1_1", "1_-1", "1_1_1", "1_1%20", "${tooLong}_1", "1_$tooLong", "${Long.MAX_VALUE}_1"
        )
        val invalidQueries = listOf("size=0", "size=51", "size=abc") + invalidCursors.map { "cursor=$it" }
        invalidQueries.forEach { query ->
            val response = mockMvc.get("/api/v1/users/me/thanks?$query") { users.bearer(this, myId) }.andReturn().response
            assertEquals(400, response.status, query)
            assertEquals("INVALID_REQUEST", JsonPath.read(response.contentAsString, "$.code"), query)
        }
    }

    @Test
    fun `로그인하지 않았거나 위조한 토큰이거나 없는 사용자면 401로 응답한다`() {
        val responses = listOf(
            mockMvc.get("/api/v1/users/me/thanks"),
            mockMvc.get("/api/v1/users/me/thanks") { header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value") },
            mockMvc.get("/api/v1/users/me/thanks") { users.bearer(this, Long.MAX_VALUE) }
        )
        responses.forEach { response ->
            response.andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("UNAUTHORIZED") }
            }
        }
    }

    private fun sendThanks(postId: Long, userId: Long) {
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, userId) }.andExpect { status { isOk() } }
    }

    // 보내기 API는 시각을 고를 수 없고 1분에 10번까지라 DB에 직접 넣습니다.
    private fun insertThanks(postId: Long, userId: Long, createdAt: Instant) {
        jdbcTemplate.update(
            "insert into post_thanks (post_id, user_id, created_at) values (?, ?, ?)",
            postId, userId, Timestamp.from(createdAt)
        )
    }

    private fun getMyPage(userId: Long, query: String): String =
        mockMvc.get("/api/v1/users/me/thanks?$query") { users.bearer(this, userId) }
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsString

    private fun getThankedPostCount(userId: Long): Int {
        val response = mockMvc.get("/api/v1/users/me/stats") { users.bearer(this, userId) }.andReturn().response
        return JsonPath.read(response.contentAsString, "$.thankedPostCount")
    }

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun nextCursor(page: String): String? = JsonPath.read(page, "$.nextCursor")

    // 글쓰기는 1시간에 10개까지라 글마다 다른 사람이 씁니다.
    private fun createPostIds(count: Int): List<Long> = List(count) { createPostId(users.newAuthorId()) }

    private fun createPostId(authorId: Long): Long {
        val response = users.createPost(authorId, postBody()).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
