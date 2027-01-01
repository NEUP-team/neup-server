package com.neup.server.comment

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetCommentTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `로그인 없이 댓글 목록의 항목과 같은 형태로 그 댓글만 준다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        createCommentId(postId, readerId, "앞 댓글")
        val commentId = createCommentId(postId, readerId, "첫 줄\\n둘째 줄")
        createCommentId(postId, readerId, "뒤 댓글")

        val body = getOk(postId, commentId, null)

        assertEquals("첫 줄\n둘째 줄", JsonPath.read(body, "$.content"))
        assertEquals(false, JsonPath.read(body, "$.isMine"))
        val list = mockMvc.get("/api/v1/posts/$postId/comments").andReturn().response.contentAsString
        assertEquals(JsonPath.read<Map<String, Any?>>(list, "$.items[1]"), JsonPath.read<Map<String, Any?>>(body, "$"))
    }

    @Test
    fun `isMine은 댓글을 쓴 사람에게만, isPostAuthor는 글쓴이의 댓글에만 true다`() {
        val authorId = users.newAuthorId()
        val readerId = users.newAuthorId()
        val postId = createPostId(authorId)
        val readerCommentId = createCommentId(postId, readerId)
        val authorCommentId = createCommentId(postId, authorId)

        val readerComment = getOk(postId, readerCommentId, readerId)
        assertEquals(true, JsonPath.read(readerComment, "$.isMine"))
        assertEquals(false, JsonPath.read(readerComment, "$.isPostAuthor"))
        val authorComment = getOk(postId, authorCommentId, readerId)
        assertEquals(false, JsonPath.read(authorComment, "$.isMine"))
        assertEquals(true, JsonPath.read(authorComment, "$.isPostAuthor"))
    }

    @Test
    fun `hasSentThanks는 보는 사람이 아니라 댓글 쓴 사람이 덕분에 빠졌어요를 보냈을 때만 true다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val viewerId = users.newAuthorId()
        val commentId = createCommentId(postId, readerId)
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, viewerId) }.andExpect { status { isOk() } }
        assertEquals(false, JsonPath.read(getOk(postId, commentId, viewerId), "$.hasSentThanks"))

        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }.andExpect { status { isOk() } }
        assertEquals(true, JsonPath.read(getOk(postId, commentId, viewerId), "$.hasSentThanks"))
    }

    @Test
    fun `없거나 지웠거나 다른 글의 댓글이면 404로 응답한다`() {
        val readerId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        val otherPostId = createPostId(users.newAuthorId())
        val otherCommentId = createCommentId(otherPostId, readerId)
        val deletedId = createCommentId(postId, readerId)
        mockMvc.delete("/api/v1/posts/$postId/comments/$deletedId") { users.bearer(this, readerId) }
            .andExpect { status { isNoContent() } }

        listOf(Long.MAX_VALUE, 0, -1, otherCommentId, deletedId).forEach { commentId ->
            assertError(404, "COMMENT_NOT_FOUND", "$postId/comments/$commentId", readerId)
        }
    }

    @Test
    fun `숨겨진 댓글은 쓴 사람에게도 404이고 되살리면 다시 준다`() {
        val readerId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, readerId)
        jdbcTemplate.update(
            "insert into hidden_contents (target_type, post_id, comment_id) values ('COMMENT', ?, ?)",
            postId, commentId
        )
        assertError(404, "COMMENT_NOT_FOUND", "$postId/comments/$commentId", readerId)

        jdbcTemplate.update("update hidden_contents set status = 'RESTORED' where comment_id = ?", commentId)
        getOk(postId, commentId, readerId)
    }

    @Test
    fun `탈퇴한 사람의 댓글이면 404로 응답한다`() {
        val leaverId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, leaverId)
        withdraw(leaverId)

        assertError(404, "COMMENT_NOT_FOUND", "$postId/comments/$commentId", null)
    }

    @Test
    fun `없거나 지웠거나 탈퇴한 사람의 글이면 글이 없다고 404로 응답한다`() {
        val readerId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val leaverId = users.newAuthorId()
        val deletedPostId = createPostId(authorId)
        val leaverPostId = createPostId(leaverId)
        val onDeletedId = createCommentId(deletedPostId, readerId)
        val onLeaverId = createCommentId(leaverPostId, readerId)
        mockMvc.delete("/api/v1/posts/$deletedPostId") { users.bearer(this, authorId) }
            .andExpect { status { isNoContent() } }
        withdraw(leaverId)

        listOf(
            "${Long.MAX_VALUE}/comments/$onDeletedId",
            "$deletedPostId/comments/$onDeletedId",
            "$leaverPostId/comments/$onLeaverId"
        ).forEach { path -> assertError(404, "POST_NOT_FOUND", path, readerId) }
    }

    @Test
    fun `숨겨진 글의 댓글은 글쓴이에게만 준다`() {
        val authorId = users.newAuthorId()
        val readerId = users.newAuthorId()
        val postId = createPostId(authorId)
        val commentId = createCommentId(postId, readerId)
        jdbcTemplate.update("insert into hidden_contents (target_type, post_id) values ('POST', ?)", postId)

        getOk(postId, commentId, authorId)
        assertError(404, "POST_NOT_FOUND", "$postId/comments/$commentId", readerId)
        assertError(404, "POST_NOT_FOUND", "$postId/comments/$commentId", null)
    }

    @Test
    fun `번호가 숫자가 아니거나 너무 크면 400으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val tooLong = "9".repeat(30)

        listOf("$postId/comments/abc", "$postId/comments/$tooLong", "abc/comments/1").forEach { path ->
            assertError(400, "INVALID_REQUEST", path, null)
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId())

        mockMvc.get("/api/v1/posts/$postId/comments/$commentId") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun getOk(postId: Long, commentId: Long, viewerId: Long?): String =
        mockMvc.get("/api/v1/posts/$postId/comments/$commentId") { viewerId?.let { users.bearer(this, it) } }
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsString

    private fun assertError(status: Int, code: String, path: String, viewerId: Long?) {
        val response = mockMvc.get("/api/v1/posts/$path") { viewerId?.let { users.bearer(this, it) } }
            .andReturn().response
        assertEquals(status, response.status, path)
        assertEquals(code, JsonPath.read(response.contentAsString, "$.code"), path)
    }

    private fun withdraw(userId: Long) {
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, userId) }.andExpect { status { isNoContent() } }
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
        val body = users.createPost(authorId).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
