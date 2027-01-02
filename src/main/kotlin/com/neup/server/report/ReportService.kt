package com.neup.server.report

import com.neup.server.comment.CommentRepository
import com.neup.server.common.ApiException
import com.neup.server.common.CursorParser
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.moderation.ContentHider
import com.neup.server.post.Post
import com.neup.server.post.PostRepository
import com.neup.server.user.User
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Service
@EnableConfigurationProperties(ReportProperties::class)
class ReportService(
    private val reportRepository: ReportRepository,
    private val postRepository: PostRepository,
    private val commentRepository: CommentRepository,
    private val userRepository: UserRepository,
    private val contentHider: ContentHider,
    private val rateLimiter: RateLimiter,
    private val properties: ReportProperties,
    private val clock: Clock
) {

    @Transactional
    fun reportPost(userId: Long, postId: Long, request: ReportRequest) {
        checkRateLimit(userId)
        postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        contentHider.lock(postId, commentId = null)
        val reporter = lockReporter(userId)
        // 동시에 들어온 신고가 서로를 세지 못해 숨김을 놓치지 않게 글 줄을 잠근 뒤 저장하고 셉니다.
        val post = postRepository.findActiveByIdForUpdate(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val postAuthorId = post.author.id
        if (postAuthorId == userId) throw ApiException(ErrorCode.CANNOT_REPORT_OWN_POST)
        if (reportRepository.existsByReporterIdAndTargetTypeAndPostId(userId, ReportTargetType.POST, postId)) return
        checkDailyLimit(userId)
        saveAndRequestReview(
            reporter = reporter,
            targetType = ReportTargetType.POST,
            postId = postId,
            commentId = null,
            targetUserId = postAuthorId,
            request = request,
            contentSnapshot = postSnapshot(post)
        )
    }

    @Transactional
    fun reportComment(userId: Long, postId: Long, commentId: Long, request: ReportRequest) {
        checkRateLimit(userId)
        postRepository.findAuthorIdById(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        contentHider.lock(postId, commentId)
        val reporter = lockReporter(userId)
        val comment = commentRepository.findVisibleForUpdate(commentId, postId)
            ?: throw ApiException(ErrorCode.COMMENT_NOT_FOUND)
        val commentAuthorId = comment.author.id
        if (commentAuthorId == userId) throw ApiException(ErrorCode.CANNOT_REPORT_OWN_COMMENT)
        if (reportRepository.existsByReporterIdAndTargetTypeAndCommentId(userId, ReportTargetType.COMMENT, commentId)) {
            return
        }
        checkDailyLimit(userId)
        saveAndRequestReview(
            reporter = reporter,
            targetType = ReportTargetType.COMMENT,
            postId = postId,
            commentId = commentId,
            targetUserId = commentAuthorId,
            request = request,
            contentSnapshot = comment.content
        )
    }

    @Transactional(readOnly = true)
    fun getMyPage(userId: Long, cursor: String?, size: Int): MyReportListResponse {
        val cursorId = CursorParser.parseId(cursor)
        // 토큰은 맞지만 사용자가 없으면(지워지거나 탈퇴한 계정) 로그인부터 다시 하게 합니다.
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        // 한 개를 더 읽어 다음 페이지가 있는지 압니다.
        val fetchSize = size + 1
        val reports = reportRepository.findPageByReporterId(userId, cursorId, Limit.of(fetchSize))
        val pageReports = reports.take(size)
        val nextCursor = if (reports.size > size) pageReports.last().report.id.toString() else null
        return MyReportListResponse(pageReports.map(MyReportResponse::from), nextCursor)
    }

    private fun saveAndRequestReview(
        reporter: User,
        targetType: ReportTargetType,
        postId: Long,
        commentId: Long?,
        targetUserId: Long,
        request: ReportRequest,
        contentSnapshot: String
    ) {
        val now = clock.instant()
        // 새 계정을 여러 개 만들어 남의 글을 바로 내리지 못하게, 가입한 지 얼마 안 된 계정의 신고는 저장만 합니다.
        val isCounted = !reporter.createdAt.isAfter(now.minus(properties.minReporterAge))
        val inserted = reportRepository.insertIfAbsent(
            reporterId = reporter.id,
            targetType = targetType.name,
            postId = postId,
            commentId = commentId,
            targetUserId = targetUserId,
            reason = request.reason.name,
            detail = normalizeDetail(request.detail),
            contentSnapshot = contentSnapshot,
            isCounted = isCounted,
            createdAt = now
        )
        if (inserted == 0) return
        val lastDecidedAt = contentHider.findLastDecidedAt(postId, commentId) ?: Instant.EPOCH
        val reasonCounts = reportRepository.countReasons(targetType, postId, commentId, lastDecidedAt)
        val countedTotal = reasonCounts.sumOf { it.countedCount }.toInt()
        if (isCounted && countedTotal >= properties.hideThreshold) {
            contentHider.hide(
                targetType = targetType,
                postId = postId,
                commentId = commentId,
                targetUserId = targetUserId,
                reportCount = countedTotal,
                reportReasons = describeReasons(reasonCounts) { it.countedCount },
                contentSnapshot = contentSnapshot
            )
            return
        }
        contentHider.addWaiting(
            targetType = targetType,
            postId = postId,
            commentId = commentId,
            targetUserId = targetUserId,
            reportCount = reasonCounts.sumOf { it.count }.toInt(),
            reportReasons = describeReasons(reasonCounts) { it.count },
            contentSnapshot = contentSnapshot
        )
    }

    private fun describeReasons(reasonCounts: List<ReportReasonCount>, countOf: (ReportReasonCount) -> Long): String =
        reasonCounts.filter { countOf(it) > 0 }
            .sortedByDescending(countOf)
            .joinToString(", ") { "${it.reason} ${countOf(it)}" }

    private fun checkRateLimit(userId: Long) {
        if (!rateLimiter.tryAcquire("REPORT:$userId", properties.maxReportsPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    // 같은 사람이 동시에 여러 번 보내도 하루 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
    private fun lockReporter(userId: Long): User =
        userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)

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
        val guides = post.guides.joinToString("\n") { guide -> "- ${guide.kind} ${guide.title} ${guide.url}" }
        val hooks = post.hooks.sorted().joinToString(", ")
        return listOf(
            "대상: ${post.subjectName}",
            "종류: ${post.category}",
            "빠진 이유: ${post.reason}",
            "다음 한 걸음: ${post.nextStep ?: ""}",
            "빠지는 포인트: $hooks",
            "입문 자료:",
            guides
        ).joinToString("\n")
    }

    companion object {
        private val REPORT_LIMIT_WINDOW = Duration.ofDays(1)
    }
}
