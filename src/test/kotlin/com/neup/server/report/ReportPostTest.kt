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
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ReportPostTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val reportRepository: ReportRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `남의 글을 신고하면 사유와 신고한 순간의 내용이 남는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val reporterId = users.newUserId()

        reportPost(postId, reporterId, """{"reason":"SPAM","detail":"  같은 링크를 계속 올려요  "}""").andExpect {
            status { isNoContent() }
        }

        val report = reportsOf(reporterId).single()
        assertEquals(ReportTargetType.POST, report.targetType)
        assertEquals(postId, report.postId)
        assertNull(report.commentId)
        assertEquals(authorId, report.targetUserId)
        assertEquals(ReportReason.SPAM, report.reason)
        assertEquals("같은 링크를 계속 올려요", report.detail)
        assertEquals(
            """
            대상: 뜨개질
            종류: HOBBY
            빠진 이유: 실 한 타래가 목도리가 되는 걸 보면
            멈출 수가 없어요.
            다음 한 걸음: 동네 뜨개 모임에 가 보기
            빠지는 포인트: HANDMADE_JOY, COMFORT
            입문 자료:
            - VIDEO 첫 목도리 뜨기 https://www.youtube.com/watch?v=abc
            - LINK 실 고르는 법 http://example.com/yarn
            """.trimIndent(),
            report.contentSnapshot
        )
    }

    @Test
    fun `모든 신고 사유가 그대로 남는다`() {
        val postId = createPostId(users.newAuthorId())

        ReportReason.entries.forEach { reason ->
            val reporterId = users.newUserId()
            reportPost(postId, reporterId, """{"reason":"$reason"}""").andExpect { status { isNoContent() } }
            assertEquals(reason, reportsOf(reporterId).single().reason)
        }
    }

    @Test
    fun `설명이 없거나 공백뿐이면 설명 없이 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val firstReporterId = users.newUserId()
        val secondReporterId = users.newUserId()

        reportPost(postId, firstReporterId, """{"reason":"OTHER"}""").andExpect { status { isNoContent() } }
        reportPost(postId, secondReporterId, """{"reason":"OTHER","detail":"   "}""").andExpect {
            status { isNoContent() }
        }

        assertNull(reportsOf(firstReporterId).single().detail)
        assertNull(reportsOf(secondReporterId).single().detail)
    }

    @Test
    fun `같은 글을 다시 신고해도 오류 없이 처음 신고만 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val reporterId = users.newUserId()
        reportPost(postId, reporterId, """{"reason":"SPAM"}""")

        reportPost(postId, reporterId, """{"reason":"ABUSE"}""").andExpect { status { isNoContent() } }

        val report = reportsOf(reporterId).single()
        assertEquals(ReportReason.SPAM, report.reason)
    }

    @Test
    fun `로그인하지 않으면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.post("/api/v1/posts/$postId/reports") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"reason":"SPAM"}"""
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `탈퇴 등으로 없는 사용자의 토큰이면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        reportPost(postId, Long.MAX_VALUE, """{"reason":"SPAM"}""").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `내 글을 신고하면 403으로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        reportPost(postId, authorId, """{"reason":"SPAM"}""").andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("CANNOT_REPORT_OWN_POST") }
        }
        assertEquals(0, reportsOf(authorId).size)
    }

    @Test
    fun `없거나 지운 글이면 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect {
            status { isNoContent() }
        }
        val reporterId = users.newUserId()

        reportPost(postId, reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        reportPost(Long.MAX_VALUE, reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `사유가 없거나 모르는 값이거나 설명이 규칙을 어기면 400으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val reporterId = users.newUserId()
        val tooLongDetail = "가".repeat(201)
        val invalidBodies = listOf(
            """{}""",
            """{"reason":null}""",
            """{"reason":"BORING"}""",
            """{"reason":"SPAM","detail":"$tooLongDetail"}""",
            """{"reason":"SPAM","detail":"방향\u202E바꾸기"}""",
            """{"reason":"SPAM","detail":"탭\t문자"}"""
        )

        invalidBodies.forEach { body ->
            reportPost(postId, reporterId, body).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
        assertEquals(0, reportsOf(reporterId).size)
    }

    @Test
    fun `설명은 200자와 줄바꿈까지 받는다`() {
        val postId = createPostId(users.newAuthorId())
        val reporterId = users.newUserId()
        val detail = "가".repeat(199) + "\\n"

        reportPost(postId, reporterId, """{"reason":"ABUSE","detail":"$detail"}""").andExpect {
            status { isNoContent() }
        }
    }

    @Test
    fun `숫자가 아닌 글 번호는 400으로 응답한다`() {
        reportPost("abc", users.newUserId(), """{"reason":"SPAM"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `한 사람이 1분에 11번째로 신고하면 429로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val reporterId = users.newUserId()
        repeat(10) {
            reportPost(postId, reporterId, """{"reason":"SPAM"}""").andExpect { status { isNoContent() } }
        }

        reportPost(postId, reporterId, """{"reason":"SPAM"}""").andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
    }

    private fun reportPost(postId: Any, userId: Long, body: String): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/reports") {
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
}
