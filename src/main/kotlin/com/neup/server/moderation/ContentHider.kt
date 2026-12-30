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
