package com.neup.server.report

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
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ReportCommentTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val reportRepository: ReportRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `남의 댓글을 신고하면 사유와 신고한 순간의 내용이 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val commenterId = users.newAuthorId()
        val commentId = createCommentId(postId, commenterId, "광고 링크 눌러 보세요\n두 번째 줄")
        val reporterId = users.newUserId()

        reportComment(postId, commentId, reporterId, """{"reason":"SPAM","detail":"광고"}""").andExpect {
            status { isNoContent() }
        }

        val report = reportsOf(reporterId).single()
        assertEquals(ReportTargetType.COMMENT, report.targetType)
        assertEquals(postId, report.postId)
        assertEquals(commentId, report.commentId)
        assertEquals(commenterId, report.targetUserId)
        assertEquals(ReportReason.SPAM, report.reason)
        assertEquals("광고", report.detail)
        assertEquals("광고 링크 눌러 보세요\n두 번째 줄", report.contentSnapshot)
    }

    @Test
    fun `최애를 깎아내리는 댓글로 신고하면 그 사유가 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId(), "이걸 왜 좋아해요?")
        val reporterId = users.newUserId()

        reportComment(postId, commentId, reporterId, """{"reason":"SUBJECT_BASHING"}""").andExpect {
            status { isNoContent() }
        }

        assertEquals(ReportReason.SUBJECT_BASHING, reportsOf(reporterId).single().reason)
    }

    @Test
    fun `신고한 댓글을 쓴 사람이나 글쓴이가 지워도 신고와 내용은 남는다`() {
        val postAuthorId = users.newAuthorId()
        val postId = createPostId(postAuthorId)
        val commenterId = users.newAuthorId()
        listOf(commenterId, postAuthorId).forEach { deleterId ->
            val commentId = createCommentId(postId, commenterId, "지울 댓글")
            val reporterId = users.newUserId()
            reportComment(postId, commentId, reporterId, """{"reason":"ABUSE"}""")

            mockMvc.delete("/api/v1/posts/$postId/comments/$commentId") { users.bearer(this, deleterId) }.andExpect {
                status { isNoContent() }
            }

            val report = reportsOf(reporterId).single()
            assertEquals(commentId, report.commentId)
            assertEquals("지울 댓글", report.contentSnapshot)
        }
    }

    @Test
    fun `같은 댓글을 다시 신고해도 오류 없이 처음 신고만 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId(), "댓글")
        val reporterId = users.newUserId()
        reportComment(postId, commentId, reporterId, """{"reason":"SPAM"}""")

        reportComment(postId, commentId, reporterId, """{"reason":"ABUSE"}""").andExpect {
            status { isNoContent() }
        }

        assertEquals(ReportReason.SPAM, reportsOf(reporterId).single().reason)
    }

    @Test
    fun `글 신고와 그 글의 댓글 신고는 따로 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId(), "댓글")
        val reporterId = users.newUserId()

        mockMvc.post("/api/v1/posts/$postId/reports") {
            users.bearer(this, reporterId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"reason":"SPAM"}"""
        }.andExpect { status { isNoContent() } }
        reportComment(postId, commentId, reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isNoContent() }
        }

        val targetTypes = reportsOf(reporterId).map { report -> report.targetType }.toSet()
        assertEquals(setOf(ReportTargetType.POST, ReportTargetType.COMMENT), targetTypes)
    }

    @Test
    fun `내 댓글을 신고하면 403으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val commenterId = users.newAuthorId()
        val commentId = createCommentId(postId, commenterId, "내 댓글")

        reportComment(postId, commentId, commenterId, """{"reason":"SPAM"}""").andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("CANNOT_REPORT_OWN_COMMENT") }
        }
        assertEquals(0, reportsOf(commenterId).size)
    }

    @Test
    fun `글쓴이는 자기 글에 달린 남의 댓글을 신고할 수 있다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val commentId = createCommentId(postId, users.newAuthorId(), "남의 댓글")

        reportComment(postId, commentId, authorId, """{"reason":"ABUSE"}""").andExpect {
            status { isNoContent() }
        }
    }

    @Test
    fun `로그인하지 않으면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId(), "댓글")

        mockMvc.post("/api/v1/posts/$postId/comments/$commentId/reports") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"reason":"SPAM"}"""
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `없는 댓글이나 다른 글의 댓글이면 404로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val otherPostId = createPostId(users.newAuthorId())
        val otherCommentId = createCommentId(otherPostId, users.newAuthorId(), "다른 글 댓글")
        val reporterId = users.newUserId()

        reportComment(postId, Long.MAX_VALUE, reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("COMMENT_NOT_FOUND") }
        }
        reportComment(postId, otherCommentId, reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("COMMENT_NOT_FOUND") }
        }
        assertEquals(0, reportsOf(reporterId).size)
    }

    @Test
    fun `지운 글의 댓글이면 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val commentId = createCommentId(postId, users.newAuthorId(), "댓글")
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect {
            status { isNoContent() }
        }

        reportComment(postId, commentId, users.newUserId(), """{"reason":"SPAM"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `잘못된 사유나 숫자가 아닌 번호는 400으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId(), "댓글")
        val reporterId = users.newUserId()

        reportComment(postId, commentId, reporterId, """{"reason":"BORING"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
        reportComment(postId, "abc", reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `글 신고와 댓글 신고를 합쳐 1분에 11번째면 429로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId(), "댓글")
        val reporterId = users.newUserId()
        repeat(5) {
            mockMvc.post("/api/v1/posts/$postId/reports") {
                users.bearer(this, reporterId)
                contentType = MediaType.APPLICATION_JSON
                content = """{"reason":"SPAM"}"""
            }.andExpect { status { isNoContent() } }
            reportComment(postId, commentId, reporterId, """{"reason":"SPAM"}""").andExpect {
                status { isNoContent() }
            }
        }

        reportComment(postId, commentId, reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
    }

    private fun reportComment(postId: Long, commentId: Any, userId: Long, body: String): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/comments/$commentId/reports") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun reportsOf(reporterId: Long): List<Report> =
        reportRepository.findAll().filter { report -> report.reporterId == reporterId }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }

    private fun createCommentId(postId: Long, authorId: Long, content: String): Long {
        val escapedContent = content.replace("\n", "\\n")
        val body = mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, authorId)
            contentType = MediaType.APPLICATION_JSON
            this.content = """{"content":"$escapedContent"}"""
        }.andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
