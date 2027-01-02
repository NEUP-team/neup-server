package com.neup.server.moderation

import com.neup.server.report.ReportTargetType
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Component
class ContentHider(
    private val hiddenContentRepository: HiddenContentRepository,
    private val clock: Clock
) {

    @Transactional(readOnly = true)
    fun findLastDecidedAt(postId: Long, commentId: Long?): Instant? =
        hiddenContentRepository.findByPostIdAndCommentId(postId, commentId)?.decidedAt

    @Transactional(readOnly = true)
    fun isPostUnderReview(postId: Long): Boolean =
        hiddenContentRepository.findByPostIdAndCommentId(postId, null)?.status == HiddenContentStatus.HIDDEN

    @Transactional
    fun lock(postId: Long, commentId: Long?) {
        hiddenContentRepository.lockReportsOf(commentId ?: postId)
        hiddenContentRepository.lockByTarget(postId, commentId)
    }

    // 숨기지 않고 운영자가 볼 목록에만 넣습니다. 쓴 사람에게는 알리지 않습니다.
    @Transactional
    fun addWaiting(
        targetType: ReportTargetType,
        postId: Long,
        commentId: Long?,
        targetUserId: Long,
        reportCount: Int,
        reportReasons: String,
        contentSnapshot: String
    ) {
        hiddenContentRepository.addWaiting(
            targetType = targetType.name,
            postId = postId,
            commentId = commentId,
            targetUserId = targetUserId,
            reportCount = reportCount,
            reportReasons = reportReasons,
            contentSnapshot = contentSnapshot,
            createdAt = clock.instant()
        )
    }

    // 글·댓글의 hidden_at과 댓글 수는 hidden_contents의 DB 트리거가 같은 트랜잭션에서 바꿉니다.
    @Transactional
    fun hide(
        targetType: ReportTargetType,
        postId: Long,
        commentId: Long?,
        targetUserId: Long,
        reportCount: Int,
        reportReasons: String,
        contentSnapshot: String
    ) {
        val hidden = hiddenContentRepository.hide(
            targetType = targetType.name,
            postId = postId,
            commentId = commentId,
            targetUserId = targetUserId,
            reportCount = reportCount,
            reportReasons = reportReasons,
            contentSnapshot = contentSnapshot,
            createdAt = clock.instant()
        )
        // 운영자가 확인할 것이 생겼음을 로그 알림으로 알 수 있게 남깁니다. 내용과 쓴 사람은 남기지 않습니다.
        if (hidden > 0) log.warn("신고가 쌓여 숨김: {} postId={} commentId={}", targetType, postId, commentId)
    }

    companion object {
        private val log = LoggerFactory.getLogger(ContentHider::class.java)
    }
}
