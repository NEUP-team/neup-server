package com.neup.server.report

import com.neup.server.comment.CommentRepository
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.post.Post
import com.neup.server.post.PostRepository
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

@Service
@EnableConfigurationProperties(ReportProperties::class)
class ReportService(
    private val reportRepository: ReportRepository,
    private val postRepository: PostRepository,
    private val commentRepository: CommentRepository,
    private val userRepository: UserRepository,
    private val rateLimiter: RateLimiter,
    private val properties: ReportProperties,
    private val clock: Clock
) {

    @Transactional
    fun reportPost(userId: Long, postId: Long, request: ReportRequest) {
        checkRateLimit(userId)
        lockReporter(userId)
        val post = postRepository.findActiveById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val postAuthorId = post.author.id
        if (postAuthorId == userId) throw ApiException(ErrorCode.CANNOT_REPORT_OWN_POST)
        if (reportRepository.existsByReporterIdAndTargetTypeAndPostId(userId, ReportTargetType.POST, postId)) return
        checkDailyLimit(userId)
        reportRepository.insertIfAbsent(
            reporterId = userId,
            targetType = ReportTargetType.POST.name,
            postId = postId,
            commentId = null,
            targetUserId = postAuthorId,
            reason = request.reason.name,
            detail = normalizeDetail(request.detail),
            contentSnapshot = postSnapshot(post),
            createdAt = clock.instant()
        )
    }

    @Transactional
    fun reportComment(userId: Long, postId: Long, commentId: Long, request: ReportRequest) {
        checkRateLimit(userId)
        lockReporter(userId)
        postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val comment = commentRepository.findByIdAndPostId(commentId, postId)
            ?: throw ApiException(ErrorCode.COMMENT_NOT_FOUND)
        val commentAuthorId = comment.author.id
        if (commentAuthorId == userId) throw ApiException(ErrorCode.CANNOT_REPORT_OWN_COMMENT)
        if (reportRepository.existsByReporterIdAndTargetTypeAndCommentId(userId, ReportTargetType.COMMENT, commentId)) {
            return
        }
        checkDailyLimit(userId)
        reportRepository.insertIfAbsent(
            reporterId = userId,
            targetType = ReportTargetType.COMMENT.name,
            postId = postId,
            commentId = commentId,
            targetUserId = commentAuthorId,
            reason = request.reason.name,
            detail = normalizeDetail(request.detail),
            contentSnapshot = comment.content,
            createdAt = clock.instant()
        )
    }

    private fun checkRateLimit(userId: Long) {
        if (!rateLimiter.tryAcquire("REPORT:$userId", properties.maxReportsPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    // 같은 사람이 동시에 여러 번 보내도 하루 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
    private fun lockReporter(userId: Long) {
        userRepository.findByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
    }

    private fun checkDailyLimit(userId: Long) {
        val since = clock.instant().minus(REPORT_LIMIT_WINDOW)
        if (reportRepository.countByReporterIdAndCreatedAtAfter(userId, since) >= properties.maxReportsPerDay) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    private fun normalizeDetail(detail: String?): String? {
        val trimmed = detail?.trim() ?: return null
        return trimmed.ifEmpty { null }
    }

    // 신고 뒤에 글을 고치거나 지워도 운영에서 신고한 순간의 내용을 볼 수 있게 남깁니다.
    private fun postSnapshot(post: Post): String {
        val starters = post.starters.joinToString("\n") { starter -> "- ${starter.kind} ${starter.title} ${starter.url}" }
        val hooks = post.hooks.sorted().joinToString(", ")
        return listOf(
            "대상: ${post.subjectName}",
            "종류: ${post.category}",
            "빠진 이유: ${post.reason}",
            "다음 한 걸음: ${post.nextStep ?: ""}",
            "빠지는 포인트: $hooks",
            "입문 자료:",
            starters
        ).joinToString("\n")
    }

    companion object {
        private val REPORT_LIMIT_WINDOW = Duration.ofDays(1)
    }
}
