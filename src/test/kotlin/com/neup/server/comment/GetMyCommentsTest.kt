package com.neup.server.comment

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
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetMyCommentsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내가 쓴 댓글만 여러 글에서 모아 최근에 쓴 순서로 주고 nextCursor로 이어 준다`() {
        val myId = users.newAuthorId()
        val firstPostId = createPostId(users.newAuthorId())
        val secondPostId = createPostId(users.newAuthorId())
        val firstId = createCommentId(firstPostId, myId)
        val secondId = createCommentId(secondPostId, myId)
        val thirdId = createCommentId(firstPostId, myId)
        createCommentId(firstPostId, users.newAuthorId())

        val firstPage = getMyPage(myId, "size=2")
        assertEquals(listOf(thirdId, secondId), ids(firstPage))
        val lastPage = getMyPage(myId, "cursor=${nextCursor(firstPage)}&size=2")
        assertEquals(listOf(firstId), ids(lastPage))
        assertNull(nextCursor(lastPage))
    }

    @Test
    fun `댓글 수가 size와 같으면 다음 페이지가 없다`() {
        val myId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        repeat(2) { createCommentId(postId, myId) }

        val page = getMyPage(myId, "size=2")

        assertEquals(2, ids(page).size)
        assertNull(nextCursor(page))
    }

    @Test
    fun `항목에 댓글 내용과 댓글이 달린 글의 번호와 이름과 종류가 들어 있다`() {
        val myId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, myId, "첫 줄\\n둘째 줄")

        mockMvc.get(PATH) { users.bearer(this, myId) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].length()") { value(7) }
            jsonPath("$.items[0].id") { value(commentId) }
            jsonPath("$.items[0].postId") { value(postId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].category") { value("HOBBY") }
            jsonPath("$.items[0].content") { value("첫 줄\n둘째 줄") }
            jsonPath("$.items[0].isHidden") { value(false) }
            jsonPath("$.items[0].createdAt") { isString() }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `숨겨진 내 댓글은 isHidden이 true로 나오고 되살리면 false가 된다`() {
        val myId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        val hiddenId = createCommentId(postId, myId)
        val visibleId = createCommentId(postId, myId)
        jdbcTemplate.update(
            "insert into hidden_contents (target_type, post_id, comment_id) values ('COMMENT', ?, ?)",
            postId, hiddenId
        )

        val page = getMyPage(myId, "")
        assertEquals(listOf(visibleId, hiddenId), ids(page))
        assertEquals(listOf(false, true), JsonPath.read(page, "$.items[*].isHidden"))
        assertEquals(2, getCommentCount(myId))

        jdbcTemplate.update("update hidden_contents set status = 'RESTORED' where comment_id = ?", hiddenId)
        assertEquals(listOf(false, false), JsonPath.read(getMyPage(myId, ""), "$.items[*].isHidden"))
    }

    @Test
    fun `지운 글과 숨겨진 남의 글과 탈퇴한 사람의 글에 쓴 댓글은 빠지고 남은 댓글로 페이지를 채우며 전체 개수도 같다`() {
        val myId = users.newAuthorId()
        val leaverId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val keptPostId = createPostId(authorId)
        val deletedPostId = createPostId(authorId)
        val hiddenPostId = createPostId(authorId)
        val leaverPostId = createPostId(leaverId)
        val oldId = createCommentId(keptPostId, myId)
        createCommentId(deletedPostId, myId)
        val onHiddenPostId = createCommentId(hiddenPostId, myId)
        createCommentId(leaverPostId, myId)
        val newId = createCommentId(keptPostId, myId)

        mockMvc.delete("/api/v1/posts/$deletedPostId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }
        jdbcTemplate.update("insert into hidden_contents (target_type, post_id) values ('POST', ?)", hiddenPostId)
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, leaverId) }.andExpect { status { isNoContent() } }

        val page = getMyPage(myId, "size=2")
        assertEquals(listOf(newId, oldId), ids(page))
        assertNull(nextCursor(page))
        assertEquals(2, getCommentCount(myId))

        jdbcTemplate.update("update hidden_contents set status = 'RESTORED' where post_id = ?", hiddenPostId)
        assertEquals(listOf(newId, onHiddenPostId, oldId), ids(getMyPage(myId, "")))
        assertEquals(3, getCommentCount(myId))
    }

    @Test
    fun `숨겨진 내 글에 쓴 댓글은 나에게만 나온다`() {
        val myId = users.newAuthorId()
        val otherId = users.newAuthorId()
        val postId = createPostId(myId)
        val commentId = createCommentId(postId, myId)
        createCommentId(postId, otherId)

        jdbcTemplate.update("insert into hidden_contents (target_type, post_id) values ('POST', ?)", postId)

        assertEquals(listOf(commentId), ids(getMyPage(myId, "")))
        assertEquals(1, getCommentCount(myId))
        assertEquals(emptyList(), ids(getMyPage(otherId, "")))
        assertEquals(0, getCommentCount(otherId))
    }

    @Test
    fun `이어 보는 사이에 마지막으로 본 댓글을 지워도 다음 페이지가 이어진다`() {
        val myId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        val (firstId, secondId, thirdId) = List(3) { createCommentId(postId, myId) }
        val firstPage = getMyPage(myId, "size=2")
        assertEquals(listOf(thirdId, secondId), ids(firstPage))

        mockMvc.delete("/api/v1/posts/$postId/comments/$secondId") { users.bearer(this, myId) }
            .andExpect { status { isNoContent() } }

        assertEquals(listOf(firstId), ids(getMyPage(myId, "cursor=${nextCursor(firstPage)}&size=2")))
        assertEquals(listOf(thirdId, firstId), ids(getMyPage(myId, "")))
    }

    @Test
    fun `쓴 댓글이 없으면 빈 목록을 준다`() {
        val page = getMyPage(users.newUserId(), "")

        assertEquals(emptyList(), ids(page))
        assertNull(nextCursor(page))
    }

    @Test
    fun `size를 빼면 20개까지 주고 50개까지 고를 수 있다`() {
        val myId = users.newAuthorId()
        repeat(3) { insertComments(createPostId(users.newAuthorId()), myId, 17) }

        assertEquals(20, ids(getMyPage(myId, "")).size)
        assertEquals(50, ids(getMyPage(myId, "size=50")).size)
    }

    @Test
    fun `잘못된 쿼리는 400으로 응답한다`() {
        val myId = users.newAuthorId()
        val tooLong = "9".repeat(30)
        val invalidCursors = listOf("", "abc", "0", "-1", "1_1", tooLong)
        val invalidQueries = listOf("size=0", "size=51", "size=abc") + invalidCursors.map { "cursor=$it" }
        invalidQueries.forEach { query ->
            val response = mockMvc.get("$PATH?$query") { users.bearer(this, myId) }.andReturn().response
            assertEquals(400, response.status, query)
            assertEquals("INVALID_REQUEST", JsonPath.read(response.contentAsString, "$.code"), query)
        }
    }

    @Test
    fun `로그인하지 않았거나 위조한 토큰이거나 없거나 탈퇴한 사용자면 401로 응답한다`() {
        val leaverId = users.newAuthorId()
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, leaverId) }.andExpect { status { isNoContent() } }

        val responses = listOf(
            mockMvc.get(PATH),
            mockMvc.get(PATH) { header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value") },
            mockMvc.get(PATH) { users.bearer(this, Long.MAX_VALUE) },
            mockMvc.get(PATH) { users.bearer(this, leaverId) }
        )
        responses.forEach { response ->
            response.andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("UNAUTHORIZED") }
            }
        }
    }

    private fun getMyPage(userId: Long, query: String): String =
        mockMvc.get("$PATH?$query") { users.bearer(this, userId) }
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsString

    private fun getCommentCount(userId: Long): Int {
        val response = mockMvc.get("/api/v1/users/me/stats") { users.bearer(this, userId) }.andReturn().response
        return JsonPath.read(response.contentAsString, "$.commentCount")
    }

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun nextCursor(page: String): String? = JsonPath.read(page, "$.nextCursor")

    // 쓰기 API는 1분에 10번까지라 DB에 직접 넣습니다.
    private fun insertComments(postId: Long, userId: Long, count: Int) {
        jdbcTemplate.update(
            """
            insert into post_comments (post_id, author_id, content, created_at)
            select ?, ?, '댓글', now() from generate_series(1, ?)
            """,
            postId, userId, count
        )
    }

    private fun createCommentId(postId: Long, userId: Long, content: String = "댓글"): Long {
        val body = mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            this.content = """{"content":"$content"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId, postBody()).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }

    companion object {
        private const val PATH = "/api/v1/users/me/comments"
    }
}
