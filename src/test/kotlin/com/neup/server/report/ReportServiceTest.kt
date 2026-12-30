package com.neup.server.report

import com.neup.server.TestcontainersConfiguration
import com.neup.server.comment.Comment
import com.neup.server.comment.CommentRepository
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.Post
import com.neup.server.post.PostCategory
import com.neup.server.post.PostRepository
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.repository.findByIdOrNull
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class ReportServiceTest(
    @Autowired private val reportService: ReportService,
    @Autowired private val reportRepository: ReportRepository,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val postRepository: PostRepository,
    @Autowired private val commentRepository: CommentRepository
) {

    @Test
    fun `같은 사람이 동시에 여러 번 신고해도 한 줄만 남는다`() {
        val postId = newPostId(newUserId())
        val reporterId = newUserId()
        val executor = Executors.newFixedThreadPool(8)
        val tasks = List(8) { Callable { reportService.reportPost(reporterId, postId, ReportRequest(ReportReason.SPAM)) } }

        executor.invokeAll(tasks).forEach { it.get() }
        executor.shutdown()

        assertEquals(1, reportsOf(reporterId).size)
    }

    @Test
    fun `24시간 안에 20번 신고했으면 새 신고는 429로 막는다`() {
        val authorId = newUserId()
        val reporterId = newUserId()
        val recentAt = Instant.now().minus(Duration.ofHours(23))
        repeat(20) { saveReport(reporterId, newPostId(authorId), recentAt) }

        val exception = assertThrows<ApiException> {
            reportService.reportPost(reporterId, newPostId(authorId), ReportRequest(ReportReason.SPAM))
        }

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, exception.errorCode)
        assertEquals(20, reportsOf(reporterId).size)
    }

    @Test
    fun `글을 20번 신고했으면 댓글 신고도 429로 막는다`() {
        val authorId = newUserId()
        val reporterId = newUserId()
        val recentAt = Instant.now().minus(Duration.ofHours(1))
        val postId = newPostId(authorId)
        val commentId = newCommentId(authorId, postId)
        repeat(20) { saveReport(reporterId, newPostId(authorId), recentAt) }

        val exception = assertThrows<ApiException> {
            reportService.reportComment(reporterId, postId, commentId, ReportRequest(ReportReason.SPAM))
        }

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, exception.errorCode)
        assertEquals(20, reportsOf(reporterId).size)
    }

    @Test
    fun `24시간이 지난 신고는 하루 한도에 세지 않는다`() {
        val authorId = newUserId()
        val reporterId = newUserId()
        val oldAt = Instant.now().minus(Duration.ofHours(25))
        repeat(20) { saveReport(reporterId, newPostId(authorId), oldAt) }

        reportService.reportPost(reporterId, newPostId(authorId), ReportRequest(ReportReason.SPAM))

        assertEquals(21, reportsOf(reporterId).size)
    }

    @Test
    fun `하루 한도에 닿았어도 이미 신고한 글을 다시 보내면 오류 없이 넘어간다`() {
        val authorId = newUserId()
        val reporterId = newUserId()
        val recentAt = Instant.now().minus(Duration.ofHours(1))
        val reportedPostId = newPostId(authorId)
        saveReport(reporterId, reportedPostId, recentAt)
        repeat(19) { saveReport(reporterId, newPostId(authorId), recentAt) }

        reportService.reportPost(reporterId, reportedPostId, ReportRequest(ReportReason.SPAM))

        assertEquals(20, reportsOf(reporterId).size)
    }

    @Test
    fun `글이 영구로 지워지면 신고도 함께 지워진다`() {
        val postId = newPostId(newUserId())
        val reporterId = newUserId()
        reportService.reportPost(reporterId, postId, ReportRequest(ReportReason.SPAM))

        postRepository.deleteById(postId)

        assertEquals(0, reportsOf(reporterId).size)
    }

    private fun saveReport(reporterId: Long, postId: Long, createdAt: Instant) {
        val report = Report(
            reporterId = reporterId,
            targetType = ReportTargetType.POST,
            postId = postId,
            commentId = null,
            targetUserId = null,
            reason = ReportReason.SPAM,
            detail = null,
            contentSnapshot = "내용",
            isCounted = false,
            createdAt = createdAt
        )
        reportRepository.save(report)
    }

    private fun reportsOf(reporterId: Long): List<Report> =
        reportRepository.findAll().filter { report -> report.reporterId == reporterId }

    private fun newUserId(): Long = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id

    private fun newCommentId(authorId: Long, postId: Long): Long {
        val author = userRepository.findByIdOrNull(authorId) ?: error("작성자를 찾지 못함")
        return commentRepository.save(Comment(postId, author, "댓글", Instant.now())).id
    }

    private fun newPostId(authorId: Long): Long {
        val author = userRepository.findByIdOrNull(authorId) ?: error("작성자를 찾지 못함")
        val post = Post(
            author = author,
            subjectName = "뜨개질",
            category = PostCategory.HOBBY,
            reason = "빠진 이유",
            nextStep = null,
            guides = emptyList(),
            hooks = emptySet(),
            createdAt = Instant.now()
        )
        return postRepository.save(post).id
    }
}
