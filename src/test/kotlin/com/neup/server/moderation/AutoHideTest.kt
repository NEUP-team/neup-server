package com.neup.server.moderation

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.reaction.ReactionTestActions
import com.neup.server.report.ReportReason
import com.neup.server.report.ReportRequest
import com.neup.server.report.ReportService
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class AutoHideTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val reportService: ReportService,
    @Autowired private val hiddenContentRepository: HiddenContentRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `가입한 지 하루가 지난 5명이 신고하면 글을 숨기고 확인 목록에 남긴다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        repeat(4) { reportPost(postId, newOldUserId()) }
        getPost(postId).andExpect { status { isOk() } }
        assertEquals(HiddenContentStatus.WAITING, hiddenContentRepository.findByPostIdAndCommentId(postId, null)?.status)

        reportPost(postId, newOldUserId(), ReportReason.ABUSE)

        getPost(postId).andExpect { status { isNotFound() } }
        val hidden = assertNotNull(hiddenContentRepository.findByPostIdAndCommentId(postId, null))
        assertEquals(HiddenContentStatus.HIDDEN, hidden.status)
        assertEquals(authorId, hidden.targetUserId)
        assertEquals(5, hidden.reportCount)
        assertEquals("SPAM 4, ABUSE 1", hidden.reportReasons)
        assertNull(hidden.decidedAt)
    }

    @Test
    fun `가입한 지 하루가 안 된 계정의 신고는 세지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        repeat(4) { reportPost(postId, newOldUserId()) }
        repeat(5) { reportPost(postId, newUserIdJoinedAgo("23 hours 59 minutes")) }
        getPost(postId).andExpect { status { isOk() } }

        reportPost(postId, newOldUserId())

        getPost(postId).andExpect { status { isNotFound() } }
    }

    @Test
    fun `한 사람이 여러 번 신고해도 한 명으로 센다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val reporterId = newOldUserId()

        repeat(6) { reportPost(postId, reporterId) }

        getPost(postId).andExpect { status { isOk() } }
    }

    @Test
    fun `5명이 동시에 신고해도 숨김을 놓치지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        val reporterIds = List(5) { newOldUserId() }
        val request = ReportRequest(ReportReason.SPAM)
        val executor = Executors.newFixedThreadPool(5)

        executor.invokeAll(reporterIds.map { Callable { reportService.reportComment(it, postId, commentId, request) } })
            .forEach { it.get() }
        assertEquals(0, commentCountOf(postId))
        executor.invokeAll(reporterIds.map { Callable { reportService.reportPost(it, postId, request) } })
            .forEach { it.get() }
        executor.shutdown()

        getPost(postId).andExpect { status { isNotFound() } }
    }

    @Test
    fun `숨긴 글은 다른 사람의 모든 목록과 숫자에서 빠지고 지운 글처럼 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val readerId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val otherPostId = actions.createPostId(users.newAuthorId())
        actions.sendThanks(postId, readerId)
        val commentId = actions.createCommentId(postId, readerId)
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, readerId) }

        hidePost(postId)

        getAs("/api/v1/posts?size=50", readerId).andExpect { jsonPath("$.items[?(@.id == $postId)]") { isEmpty() } }
        getAs("/api/v1/posts/$otherPostId/related-posts?size=50", readerId).andExpect {
            jsonPath("$.items[?(@.id == $postId)]") { isEmpty() }
        }
        getAs("/api/v1/users/me/bookmarks", readerId).andExpect { jsonPath("$.items") { isEmpty() } }
        getAs("/api/v1/users/me/stats", readerId).andExpect { jsonPath("$.bookmarkCount") { value(0) } }
        val hiddenPaths = listOf(
            "/api/v1/posts/$postId",
            "/api/v1/posts/$postId/comments",
            "/api/v1/posts/$postId/related-posts",
            "/api/v1/users/$authorId",
            "/api/v1/users/$authorId/posts"
        )
        hiddenPaths.forEach { path ->
            getAs(path, readerId).andExpect { status { isNotFound() } }
            mockMvc.get(path).andExpect { status { isNotFound() } }
        }
        editPost(postId, readerId).andExpect { status { isNotFound() } }
        deletePost(postId, readerId).andExpect { status { isNotFound() } }
        actions.sendThanks(postId, users.newAuthorId()).andExpect { status { isNotFound() } }
        actions.deleteComment(postId, commentId, readerId).andExpect { status { isNotFound() } }
    }

    @Test
    fun `숨긴 글은 쓴 사람에게 숨겨진 글로 보이고 고칠 수는 없지만 지울 수 있다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        getAs("/api/v1/posts/$postId", authorId).andExpect { jsonPath("$.isHidden") { value(false) } }

        hidePost(postId)

        getAs("/api/v1/posts/$postId", authorId).andExpect {
            status { isOk() }
            jsonPath("$.isHidden") { value(true) }
        }
        getAs("/api/v1/posts/$postId/comments", authorId).andExpect { status { isOk() } }
        getAs("/api/v1/posts/$postId/related-posts", authorId).andExpect { status { isOk() } }
        getAs("/api/v1/users/me/posts", authorId).andExpect {
            jsonPath("$.items[0].id") { value(postId) }
            jsonPath("$.items[0].isHidden") { value(true) }
        }
        getAs("/api/v1/users/me/stats", authorId).andExpect {
            jsonPath("$.postCount") { value(1) }
            jsonPath("$.topHooks") { isEmpty() }
        }
        editPost(postId, authorId).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("POST_HIDDEN") }
        }
        deletePost(postId, authorId).andExpect { status { isNoContent() } }
        changeStatus(postId, null, "RESTORED")
        getAs("/api/v1/posts/$postId", authorId).andExpect { status { isNotFound() } }
    }

    @Test
    fun `신고로 숨긴 글은 확인 중으로 알리고 운영자가 내리거나 되살리면 확인 중이 아니다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        expectReviewState(postId, authorId, isHidden = false, isUnderReview = false)

        hidePost(postId)
        expectReviewState(postId, authorId, isHidden = true, isUnderReview = true)

        changeStatus(postId, null, "REMOVED")
        expectReviewState(postId, authorId, isHidden = true, isUnderReview = false)

        changeStatus(postId, null, "RESTORED")
        expectReviewState(postId, authorId, isHidden = false, isUnderReview = false)

        hidePost(postId)
        expectReviewState(postId, authorId, isHidden = true, isUnderReview = true)
    }

    @Test
    fun `글에 달린 댓글이 확인 중이어도 내린 글은 확인 중으로 알리지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        hideComment(postId, commentId)
        expectReviewState(postId, authorId, isHidden = false, isUnderReview = false)
        hidePost(postId)

        changeStatus(postId, null, "REMOVED")

        expectReviewState(postId, authorId, isHidden = true, isUnderReview = false)
    }

    @Test
    fun `확인 중인 글도 다른 사람과 비로그인과 위조 토큰에는 확인 중임을 알리지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        hidePost(postId)

        listOf(getAs("/api/v1/posts/$postId", users.newAuthorId()), getPost(postId)).forEach { response ->
            response.andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("POST_NOT_FOUND") }
                jsonPath("$.isUnderReview") { doesNotExist() }
            }
        }
        mockMvc.get("/api/v1/posts/$postId") { header("Authorization", "Bearer forged") }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.isUnderReview") { doesNotExist() }
        }
    }

    @Test
    fun `숨긴 댓글은 목록과 댓글 수와 글쓴이의 새 소식에서 빠지고 지울 수 없다`() {
        val authorId = users.newAuthorId()
        val commenterId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val commentId = actions.createCommentId(postId, commenterId, "나쁜 댓글")
        val keptCommentId = actions.createCommentId(postId, commenterId)
        val hiddenReactionId = actions.reactionIds(authorId).last()

        hideComment(postId, commentId)

        getAs("/api/v1/posts/$postId/comments", commenterId).andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(keptCommentId) }
        }
        assertEquals(1, commentCountOf(postId))
        assertEquals(1, actions.reactionIds(authorId).size)
        getAs("/api/v1/users/me/reactions/unseen-count", authorId).andExpect { jsonPath("$.count") { value(1) } }
        mockMvc.post("/api/v1/users/me/reactions/$hiddenReactionId/read") { users.bearer(this, authorId) }.andExpect {
            status { isNotFound() }
        }
        listOf(commenterId, authorId).forEach { userId ->
            actions.deleteComment(postId, commentId, userId).andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("COMMENT_NOT_FOUND") }
            }
        }
        assertEquals(1, commentCountOf(postId))
    }

    @Test
    fun `표에서 되살리면 글과 댓글과 댓글 수가 돌아오고 새 신고 5개가 쌓여야 다시 숨긴다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        hideComment(postId, commentId)
        hidePost(postId)

        changeStatus(postId, null, "RESTORED")
        changeStatus(postId, commentId, "RESTORED")

        getPost(postId).andExpect { status { isOk() } }
        assertEquals(1, commentCountOf(postId))
        assertNotNull(hiddenContentRepository.findByPostIdAndCommentId(postId, null)?.decidedAt)
        repeat(4) { reportPost(postId, newOldUserId()) }
        getPost(postId).andExpect { status { isOk() } }
        reportPost(postId, newOldUserId())
        getPost(postId).andExpect { status { isNotFound() } }
        val hidden = hiddenContentRepository.findByPostIdAndCommentId(postId, null)
        assertEquals(HiddenContentStatus.HIDDEN, hidden?.status)
        assertEquals(5, hidden?.reportCount)
        assertNull(hidden?.decidedAt)
    }

    @Test
    fun `표에서 내리면 계속 숨기고 댓글 수를 두 번 빼지 않으며 다시 되살릴 수 있다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        actions.createCommentId(postId, users.newAuthorId())
        hideComment(postId, commentId)

        changeStatus(postId, commentId, "REMOVED")
        assertEquals(1, commentCountOf(postId))

        changeStatus(postId, commentId, "RESTORED")
        assertEquals(2, commentCountOf(postId))
    }

    @Test
    fun `확인 목록의 줄을 지우면 되살린 것으로 본다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        hideComment(postId, commentId)

        jdbcTemplate.update("delete from hidden_contents where comment_id = ?", commentId)

        assertEquals(1, commentCountOf(postId))
    }

    @Test
    fun `숨긴 글이 영구로 지워지면 확인 목록에서도 사라진다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        hideComment(postId, commentId)
        hidePost(postId)

        jdbcTemplate.update("delete from posts where id = ?", postId)

        assertNull(hiddenContentRepository.findByPostIdAndCommentId(postId, null))
        assertNull(hiddenContentRepository.findByPostIdAndCommentId(postId, commentId))
    }

    @Test
    fun `최애를 깎아내린다는 신고도 다른 사유와 합쳐 5명이면 댓글을 숨긴다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        repeat(3) { reportComment(postId, commentId, newOldUserId(), ReportReason.SUBJECT_BASHING) }
        reportComment(postId, commentId, newOldUserId())
        assertEquals(
            HiddenContentStatus.WAITING,
            hiddenContentRepository.findByPostIdAndCommentId(postId, commentId)?.status
        )

        reportComment(postId, commentId, newOldUserId(), ReportReason.SUBJECT_BASHING)

        val hidden = assertNotNull(hiddenContentRepository.findByPostIdAndCommentId(postId, commentId))
        assertEquals(HiddenContentStatus.HIDDEN, hidden.status)
        assertEquals("SUBJECT_BASHING 4, SPAM 1", hidden.reportReasons)
        assertEquals(0, commentCountOf(postId))
    }

    @Test
    fun `댓글 신고는 글 신고 수에 더하지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, users.newAuthorId())
        repeat(4) { reportPost(postId, newOldUserId()) }

        repeat(4) { reportComment(postId, commentId, newOldUserId()) }

        getPost(postId).andExpect { status { isOk() } }
        assertEquals(1, commentCountOf(postId))
    }

    @Test
    fun `글을 숨기고 되살리면 쓴 사람의 새 소식에 알리고 신고한 사람은 알리지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)

        hidePost(postId)

        actions.getReactions(authorId).andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].type") { value("POST_HIDDEN") }
            jsonPath("$.items[0].postId") { value(postId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].author.id") { value(authorId) }
            jsonPath("$.items[0].content") { value(null) }
            jsonPath("$.items[0].violatedRule") { value(null) }
        }
        getAs("/api/v1/users/me/reactions/unseen-count", authorId).andExpect { jsonPath("$.count") { value(1) } }
        val reactionId = actions.reactionIds(authorId).single()
        mockMvc.post("/api/v1/users/me/reactions/$reactionId/read") { users.bearer(this, authorId) }.andExpect {
            status { isNoContent() }
        }

        changeStatus(postId, null, "REMOVED")
        actions.getReactions(authorId).andExpect {
            jsonPath("$.items.length()") { value(2) }
            jsonPath("$.items[0].type") { value("WARNED") }
        }
        changeStatus(postId, null, "RESTORED")
        actions.getReactions(authorId).andExpect {
            jsonPath("$.items.length()") { value(3) }
            jsonPath("$.items[0].type") { value("POST_RESTORED") }
        }
    }

    @Test
    fun `댓글을 숨기고 되살리면 댓글을 쓴 사람에게 알리고 글이 숨겨지면 그 알림은 보이지 않는다`() {
        val commenterId = users.newAuthorId()
        val postId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, commenterId, "숨길 댓글")

        hideComment(postId, commentId)

        actions.getReactions(commenterId).andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].type") { value("COMMENT_HIDDEN") }
            jsonPath("$.items[0].content") { value("숨길 댓글") }
        }
        changeStatus(postId, commentId, "RESTORED")
        assertEquals(2, actions.reactionIds(commenterId).size)

        hidePost(postId)
        assertEquals(0, actions.reactionIds(commenterId).size)
        getAs("/api/v1/users/me/reactions/unseen-count", commenterId).andExpect { jsonPath("$.count") { value(0) } }
    }

    private fun expectReviewState(postId: Long, authorId: Long, isHidden: Boolean, isUnderReview: Boolean) {
        getAs("/api/v1/posts/$postId", authorId).andExpect {
            status { isOk() }
            jsonPath("$.isHidden") { value(isHidden) }
            jsonPath("$.isUnderReview") { value(isUnderReview) }
        }
    }

    private fun editPost(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.put("/api/v1/posts/$postId") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = PostTestUsers.VALID_POST
        }

    private fun deletePost(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, userId) }

    private fun hidePost(postId: Long) = repeat(5) { reportPost(postId, newOldUserId()) }

    private fun hideComment(postId: Long, commentId: Long) =
        repeat(5) { reportComment(postId, commentId, newOldUserId()) }

    private fun reportPost(postId: Long, reporterId: Long, reason: ReportReason = ReportReason.SPAM) {
        report("/api/v1/posts/$postId/reports", reporterId, reason)
    }

    private fun reportComment(
        postId: Long,
        commentId: Long,
        reporterId: Long,
        reason: ReportReason = ReportReason.SPAM
    ) {
        report("/api/v1/posts/$postId/comments/$commentId/reports", reporterId, reason)
    }

    private fun report(path: String, reporterId: Long, reason: ReportReason) {
        mockMvc.post(path) {
            users.bearer(this, reporterId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"reason":"$reason"}"""
        }.andExpect { status { isNoContent() } }
    }

    private fun changeStatus(postId: Long, commentId: Long?, status: String) {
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

    private fun newOldUserId(): Long = newUserIdJoinedAgo("24 hours 1 minute")

    private fun newUserIdJoinedAgo(interval: String): Long {
        val userId = users.newUserId()
        jdbcTemplate.update("update users set created_at = now() - cast(? as interval) where id = ?", interval, userId)
        return userId
    }

    private fun commentCountOf(postId: Long): Int? =
        jdbcTemplate.queryForObject("select comment_count from posts where id = ?", Int::class.java, postId)

    private fun getPost(postId: Long): ResultActionsDsl = mockMvc.get("/api/v1/posts/$postId")

    private fun getAs(path: String, userId: Long): ResultActionsDsl = mockMvc.get(path) { users.bearer(this, userId) }
}
