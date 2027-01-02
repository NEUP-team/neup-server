package com.neup.server.report

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.moderation.HiddenContent
import com.neup.server.moderation.HiddenContentRepository
import com.neup.server.moderation.HiddenContentStatus
import com.neup.server.post.PostTestUsers
import com.neup.server.reaction.ReactionTestActions
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ReportResultTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val transactionTemplate: TransactionTemplate,
    @Autowired private val reportService: ReportService,
    @Autowired private val hiddenContentRepository: HiddenContentRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `한 명만 신고해도 숨기지 않고 확인 목록에 남기며 쓴 사람에게 알리지 않는다`() {
        val authorId = users.newAuthorId()
        val reporterId = users.newUserId()
        val postId = actions.createPostId(authorId)

        reportPost(postId, reporterId)

        val waiting = findHidden(postId)
        assertEquals(HiddenContentStatus.WAITING, waiting.status)
        assertEquals(1, waiting.reportCount)
        assertEquals("ABUSE 1", waiting.reportReasons)
        assertNull(waiting.decidedAt)
        mockMvc.get("/api/v1/posts/$postId").andExpect { status { isOk() } }
        assertEquals(emptyList(), reactionTypes(authorId))
        assertEquals(emptyList(), reactionTypes(reporterId))
        assertEquals(listOf("WAITING"), myStatuses(reporterId))
    }

    @Test
    fun `기다리는 줄에 신고가 더 오면 수와 사유를 고치고 처음 들어온 시각은 남긴다`() {
        val postId = actions.createPostId(users.newAuthorId())
        reportPost(postId, users.newUserId())
        val firstCreatedAt = findHidden(postId).createdAt

        reportPost(postId, users.newUserId(), ReportReason.SPAM)
        reportPost(postId, users.newUserId(), ReportReason.SPAM)

        val waiting = findHidden(postId)
        assertEquals(3, waiting.reportCount)
        assertEquals("SPAM 2, ABUSE 1", waiting.reportReasons)
        assertEquals(firstCreatedAt, waiting.createdAt)
    }

    @Test
    fun `문제없음으로 정하면 신고한 사람에게만 알리고 글은 그대로 둔다`() {
        val authorId = users.newAuthorId()
        val reporterId = users.newUserId()
        val postId = actions.createPostId(authorId)
        reportPost(postId, reporterId)

        decide(postId, null, "RESTORED")

        mockMvc.get("/api/v1/posts/$postId").andExpect { status { isOk() } }
        assertEquals(emptyList(), reactionTypes(authorId))
        assertEquals(listOf("KEPT"), myStatuses(reporterId))
        assertEquals(listOf("POST_REPORT_KEPT"), reactionTypes(reporterId))
        mockMvc.get("/api/v1/users/me/reports") { users.bearer(this, reporterId) }.andExpect {
            jsonPath("$.items[0].decidedAt") { isString() }
        }
    }

    @Test
    fun `조치하면 숨겨진 글이어도 신고한 사람 모두에게 알리고 제재와 쓴 사람은 알려 주지 않는다`() {
        val authorId = users.newAuthorId()
        val reporterIds = List(2) { users.newUserId() }
        val postId = actions.createPostId(authorId)
        reporterIds.forEach { reportPost(postId, it) }

        decide(postId, null, "REMOVED")

        mockMvc.get("/api/v1/posts/$postId").andExpect { status { isNotFound() } }
        assertEquals(listOf("WARNED", "POST_HIDDEN"), reactionTypes(authorId))
        reporterIds.forEach { reporterId ->
            assertEquals(listOf("REMOVED"), myStatuses(reporterId))
            actions.getReactions(reporterId).andExpect {
                jsonPath("$.items.length()") { value(1) }
                jsonPath("$.items[0].type") { value("POST_REPORT_REMOVED") }
                jsonPath("$.items[0].postId") { value(postId) }
                jsonPath("$.items[0].author.id") { value(reporterId) }
                jsonPath("$.items[0].content") { value(null) }
                jsonPath("$.items[0].violatedRule") { value(null) }
            }
            mockMvc.get("/api/v1/users/me/reactions/unseen-count") { users.bearer(this, reporterId) }.andExpect {
                jsonPath("$.count") { value(1) }
            }
            val reactionId = actions.reactionIds(reporterId).single()
            mockMvc.post("/api/v1/users/me/reactions/$reactionId/read") { users.bearer(this, reporterId) }.andExpect {
                status { isNoContent() }
            }
        }
    }

    @Test
    fun `댓글 신고의 결과는 그 댓글을 신고한 사람에게만 가고 댓글 내용은 담지 않는다`() {
        val postReporterId = users.newUserId()
        val commentReporterId = users.newUserId()
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId(), "나쁜 댓글")
        reportPost(postId, postReporterId)
        reportService.reportComment(commentReporterId, postId, commentId, ReportRequest(ReportReason.ABUSE))

        decide(postId, commentId, "REMOVED")

        assertEquals(listOf("COMMENT_REPORT_REMOVED"), reactionTypes(commentReporterId))
        assertEquals(listOf("REMOVED"), myStatuses(commentReporterId))
        assertEquals(listOf("WAITING"), myStatuses(postReporterId))
        assertEquals(emptyList(), reactionTypes(postReporterId))
        assertFalse(actions.getReactions(commentReporterId).andReturn().response.contentAsString.contains("나쁜 댓글"))
    }

    @Test
    fun `쓴 사람이 댓글을 지운 뒤에도 결과를 정할 수 있다`() {
        val commenterId = users.newAuthorId()
        val reporterId = users.newUserId()
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, commenterId)
        reportService.reportComment(reporterId, postId, commentId, ReportRequest(ReportReason.ABUSE))
        actions.deleteComment(postId, commentId, commenterId).andExpect { status { isNoContent() } }

        decide(postId, commentId, "REMOVED")

        assertEquals(listOf("REMOVED"), myStatuses(reporterId))
        assertEquals(listOf("COMMENT_REPORT_REMOVED"), reactionTypes(reporterId))
    }

    @Test
    fun `결정을 고치면 새 알림을 더하지 않고 이미 보낸 알림의 결과를 바꾼다`() {
        val reporterId = users.newUserId()
        val postId = actions.createPostId(users.newAuthorId())
        reportPost(postId, reporterId)
        decide(postId, null, "REMOVED")

        decide(postId, null, "RESTORED")

        assertEquals(listOf("KEPT"), myStatuses(reporterId))
        assertEquals(listOf("POST_REPORT_KEPT"), reactionTypes(reporterId))
    }

    @Test
    fun `문제없다고 한 뒤 새 신고가 오면 새 신고만 세어 다시 기다리고 앞 결과는 그대로 둔다`() {
        val firstReporterId = users.newUserId()
        val secondReporterId = users.newUserId()
        val postId = actions.createPostId(users.newAuthorId())
        reportPost(postId, firstReporterId)
        decide(postId, null, "RESTORED")
        val decidedAt = assertNotNull(findHidden(postId).decidedAt)

        reportPost(postId, secondReporterId)

        val waiting = findHidden(postId)
        assertEquals(HiddenContentStatus.WAITING, waiting.status)
        assertEquals(1, waiting.reportCount)
        assertEquals(decidedAt, waiting.decidedAt)
        assertEquals(listOf("KEPT"), myStatuses(firstReporterId))
        assertEquals(listOf("WAITING"), myStatuses(secondReporterId))
        decide(postId, null, "RESTORED")
        assertEquals(1, reactionTypes(firstReporterId).size)
        assertEquals(listOf("POST_REPORT_KEPT"), reactionTypes(secondReporterId))
    }

    @Test
    fun `어긴 규칙을 고르지 않으면 내릴 수 없고 결과도 알리지 않는다`() {
        val reporterId = users.newUserId()
        val postId = actions.createPostId(users.newAuthorId())
        reportPost(postId, reporterId)

        assertThrows<DataIntegrityViolationException> {
            jdbcTemplate.update("update hidden_contents set status = 'REMOVED' where post_id = ?", postId)
        }

        assertEquals(listOf("WAITING"), myStatuses(reporterId))
        assertEquals(emptyList(), reactionTypes(reporterId))
    }

    @Test
    fun `신고한 사람의 계정이 지워졌으면 알림 없이 결과만 남긴다`() {
        val postId = actions.createPostId(users.newAuthorId())
        reportPost(postId, users.newUserId())
        jdbcTemplate.update("update reports set reporter_id = null where post_id = ?", postId)

        decide(postId, null, "RESTORED")

        val status = jdbcTemplate.queryForObject("select status from reports where post_id = ?", String::class.java, postId)
        assertEquals("KEPT", status)
        val reactionCount =
            jdbcTemplate.queryForObject("select count(*) from reactions where post_id = ?", Int::class.java, postId)
        assertEquals(0, reactionCount)
    }

    @Test
    fun `쓴 사람이 글을 지우면 결과 알림도 보이지 않는다`() {
        val authorId = users.newAuthorId()
        val reporterId = users.newUserId()
        val postId = actions.createPostId(authorId)
        reportPost(postId, reporterId)
        decide(postId, null, "RESTORED")

        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }

        assertEquals(emptyList(), reactionTypes(reporterId))
        assertEquals(listOf("KEPT"), myStatuses(reporterId))
    }

    @Test
    fun `운영자가 글의 결과를 정하는 중에 신고가 와도 서로 기다리다 멈추지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        reportPost(postId, users.newUserId())
        val lateReporterId = users.newUserId()

        val errorCode = reportWhileRemoving(postId, null) { reportPost(postId, lateReporterId) }

        assertEquals(ErrorCode.POST_NOT_FOUND, errorCode)
    }

    @Test
    fun `운영자가 댓글의 결과를 정하는 중에 신고가 와도 서로 기다리다 멈추지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        val request = ReportRequest(ReportReason.SPAM)
        reportService.reportComment(users.newUserId(), postId, commentId, request)
        val lateReporterId = users.newUserId()

        val errorCode = reportWhileRemoving(postId, commentId) {
            reportService.reportComment(lateReporterId, postId, commentId, request)
        }

        assertEquals(ErrorCode.COMMENT_NOT_FOUND, errorCode)
    }

    @Test
    fun `자동으로 숨길 때는 세지 않은 신고의 사유를 적지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        reportPost(postId, users.newUserId(), ReportReason.ABUSE)
        repeat(5) {
            val reporterId = users.newUserId()
            jdbcTemplate.update("update users set created_at = now() - interval '2 days' where id = ?", reporterId)
            reportPost(postId, reporterId, ReportReason.SPAM)
        }

        val hidden = findHidden(postId)
        assertEquals(HiddenContentStatus.HIDDEN, hidden.status)
        assertEquals(5, hidden.reportCount)
        assertEquals("SPAM 5", hidden.reportReasons)
    }

    @Test
    fun `첫 신고가 한꺼번에 몰려도 모두 저장하고 센다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val reporterIds = List(8) { users.newUserId() }
        val executor = Executors.newFixedThreadPool(8)

        executor.invokeAll(
            reporterIds.map { Callable { reportService.reportPost(it, postId, ReportRequest(ReportReason.SPAM)) } }
        ).forEach { it.get() }
        executor.shutdown()

        assertEquals(8, findHidden(postId).reportCount)
    }

    private fun reportWhileRemoving(postId: Long, commentId: Long?, report: () -> Unit): ErrorCode? {
        val target = "where post_id = ? and comment_id is not distinct from cast(? as bigint)"
        val executor = Executors.newSingleThreadExecutor()
        lateinit var lateReport: Future<*>
        transactionTemplate.executeWithoutResult {
            jdbcTemplate.update("update hidden_contents set violated_rule = 'SPAM' $target", postId, commentId)
            lateReport = executor.submit(Callable { report() })
            waitUntilBlocked()
            jdbcTemplate.update("update hidden_contents set status = 'REMOVED' $target", postId, commentId)
        }
        val failure = assertThrows<ExecutionException> { lateReport.get(10, TimeUnit.SECONDS) }
        executor.shutdown()
        return (failure.cause as? ApiException)?.errorCode
    }

    private fun waitUntilBlocked() {
        val deadline = Instant.now().plusSeconds(10)
        val query = "select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'"
        while (jdbcTemplate.queryForObject(query, Int::class.java) == 0) {
            check(Instant.now().isBefore(deadline)) { "기다리는 요청이 없습니다." }
            Thread.sleep(20)
        }
    }

    private fun reportPost(postId: Long, reporterId: Long, reason: ReportReason = ReportReason.ABUSE) =
        reportService.reportPost(reporterId, postId, ReportRequest(reason))

    private fun decide(postId: Long, commentId: Long?, status: String) {
        val updated = jdbcTemplate.update(
            """
            update hidden_contents set status = ?, violated_rule = 'SPAM'
            where post_id = ? and comment_id is not distinct from cast(? as bigint)
            """,
            status,
            postId,
            commentId
        )
        assertEquals(1, updated)
    }

    private fun findHidden(postId: Long): HiddenContent =
        assertNotNull(hiddenContentRepository.findByPostIdAndCommentId(postId, null))

    private fun reactionTypes(userId: Long): List<String> =
        JsonPath.read(actions.getReactions(userId).andReturn().response.contentAsString, "$.items[*].type")

    private fun myStatuses(userId: Long): List<String> {
        val response = mockMvc.get("/api/v1/users/me/reports") { users.bearer(this, userId) }
            .andExpect { status { isOk() } }.andReturn().response
        return JsonPath.read(response.contentAsString, "$.items[*].status")
    }
}
