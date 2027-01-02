package com.neup.server.report

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.reaction.ReactionTestActions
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
import kotlin.test.assertFalse
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetMyReportsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `내가 한 신고만 최근에 한 순서로 주고 nextCursor로 이어 준다`() {
        val myId = users.newUserId()
        val postIds = List(3) { actions.createPostId(users.newAuthorId()) }
        postIds.forEach { reportPost(it, myId) }
        reportPost(postIds.first(), users.newUserId())

        val firstPage = getMyPage(myId, "?size=2")
        assertEquals(listOf(postIds[2], postIds[1]), postIdsOf(firstPage))
        val cursor = JsonPath.read<String>(firstPage, "$.nextCursor")
        val lastPage = getMyPage(myId, "?cursor=$cursor&size=2")
        assertEquals(listOf(postIds[0]), postIdsOf(lastPage))
        assertNull(JsonPath.read<String?>(lastPage, "$.nextCursor"))
        assertNull(JsonPath.read<String?>(getMyPage(myId, "?size=3"), "$.nextCursor"))
    }

    @Test
    fun `글 신고와 댓글 신고의 항목에 신고한 내용이 들어 있고 쓴 사람은 알려 주지 않는다`() {
        val myId = users.newUserId()
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId(), "나쁜 댓글")
        reportPost(postId, myId)
        reportComment(postId, commentId, myId)

        mockMvc.get(PATH) { users.bearer(this, myId) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(2) }
            jsonPath("$.items[0].length()") { value(12) }
            jsonPath("$.items[0].targetType") { value("COMMENT") }
            jsonPath("$.items[0].postId") { value(postId) }
            jsonPath("$.items[0].commentId") { value(commentId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].content") { value("나쁜 댓글") }
            jsonPath("$.items[0].reason") { value("ABUSE") }
            jsonPath("$.items[0].detail") { value("자세한 내용") }
            jsonPath("$.items[0].status") { value("WAITING") }
            jsonPath("$.items[0].isPostVisible") { value(true) }
            jsonPath("$.items[0].createdAt") { isString() }
            jsonPath("$.items[0].decidedAt") { value(null) }
            jsonPath("$.items[1].targetType") { value("POST") }
            jsonPath("$.items[1].commentId") { value(null) }
            jsonPath("$.items[1].content") { value(null) }
        }
    }

    @Test
    fun `숨겨진 글은 이름만 보여 주고 지웠거나 탈퇴한 사람의 글은 이름도 비운다`() {
        val myId = users.newUserId()
        val authorId = users.newAuthorId()
        val leaverId = users.newAuthorId()
        val hiddenPostId = actions.createPostId(authorId)
        val deletedPostId = actions.createPostId(authorId)
        val leaverPostId = actions.createPostId(leaverId)
        listOf(hiddenPostId, deletedPostId, leaverPostId).forEach { postId ->
            val commentId = actions.createCommentId(postId, users.newAuthorId())
            reportComment(postId, commentId, myId)
        }
        jdbcTemplate.update("insert into hidden_contents (target_type, post_id) values ('POST', ?)", hiddenPostId)
        mockMvc.delete("/api/v1/posts/$deletedPostId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, leaverId) }.andExpect { status { isNoContent() } }

        val page = getMyPage(myId)

        assertEquals(listOf(leaverPostId, deletedPostId, hiddenPostId), postIdsOf(page))
        assertEquals(listOf(null, null, "뜨개질"), JsonPath.read(page, "$.items[*].subjectName"))
        assertEquals(listOf(null, null, null), JsonPath.read(page, "$.items[*].content"))
        assertEquals(listOf(false, false, false), JsonPath.read(page, "$.items[*].isPostVisible"))
    }

    @Test
    fun `지웠거나 숨겨졌거나 탈퇴한 사람의 댓글은 신고 기록만 남고 내용은 비운다`() {
        val myId = users.newUserId()
        val commenterId = users.newAuthorId()
        val leaverId = users.newAuthorId()
        val postId = actions.createPostId(users.newAuthorId())
        val deletedId = actions.createCommentId(postId, commenterId, "비밀")
        val hiddenId = actions.createCommentId(postId, commenterId, "비밀")
        val leaverCommentId = actions.createCommentId(postId, leaverId, "비밀")
        listOf(deletedId, hiddenId, leaverCommentId).forEach { reportComment(postId, it, myId) }
        actions.deleteComment(postId, deletedId, commenterId).andExpect { status { isNoContent() } }
        jdbcTemplate.update(
            "update hidden_contents set status = 'HIDDEN' where comment_id = ?",
            hiddenId
        )
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, leaverId) }.andExpect { status { isNoContent() } }

        val page = getMyPage(myId)

        val commentIds = JsonPath.read<List<Number>>(page, "$.items[*].commentId").map { it.toLong() }
        assertEquals(listOf(leaverCommentId, hiddenId, deletedId), commentIds)
        assertEquals(listOf(true, true, true), JsonPath.read(page, "$.items[*].isPostVisible"))
        assertFalse(page.contains("비밀"))
    }

    @Test
    fun `신고한 적이 없으면 빈 목록을 준다`() {
        val page = getMyPage(users.newUserId())

        assertEquals(emptyList(), postIdsOf(page))
        assertNull(JsonPath.read<String?>(page, "$.nextCursor"))
    }

    @Test
    fun `잘못된 쿼리는 400으로 응답한다`() {
        val myId = users.newUserId()
        listOf("size=0", "size=51", "size=abc", "cursor=", "cursor=abc", "cursor=0", "cursor=-1").forEach { query ->
            val response = mockMvc.get("$PATH?$query") { users.bearer(this, myId) }.andReturn().response
            assertEquals(400, response.status, query)
            assertEquals("INVALID_REQUEST", JsonPath.read(response.contentAsString, "$.code"), query)
        }
    }

    @Test
    fun `로그인하지 않았거나 위조한 토큰이거나 없거나 탈퇴한 사용자면 401로 응답한다`() {
        val leaverId = users.newUserId()
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, leaverId) }.andExpect { status { isNoContent() } }

        listOf(
            mockMvc.get(PATH),
            mockMvc.get(PATH) { header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value") },
            mockMvc.get(PATH) { users.bearer(this, Long.MAX_VALUE) },
            mockMvc.get(PATH) { users.bearer(this, leaverId) }
        ).forEach { response ->
            response.andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("UNAUTHORIZED") }
            }
        }
    }

    private fun reportPost(postId: Long, userId: Long) = report("/api/v1/posts/$postId/reports", userId)

    private fun reportComment(postId: Long, commentId: Long, userId: Long) =
        report("/api/v1/posts/$postId/comments/$commentId/reports", userId)

    private fun report(path: String, userId: Long) {
        mockMvc.post(path) {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"reason":"ABUSE","detail":"자세한 내용"}"""
        }.andExpect { status { isNoContent() } }
    }

    private fun getMyPage(userId: Long, query: String = ""): String =
        mockMvc.get("$PATH$query") { users.bearer(this, userId) }.andExpect { status { isOk() } }
            .andReturn().response.getContentAsString(Charsets.UTF_8)

    private fun postIdsOf(page: String): List<Long> =
        JsonPath.read<List<Number>>(page, "$.items[*].postId").map { it.toLong() }

    companion object {
        private const val PATH = "/api/v1/users/me/reports"
    }
}
