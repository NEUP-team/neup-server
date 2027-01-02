package com.neup.server.report

import java.time.Instant

data class MyReportResponse(
    val id: Long,
    val targetType: ReportTargetType,
    val postId: Long,
    val commentId: Long?,
    val subjectName: String?,
    val content: String?,
    val reason: ReportReason,
    val detail: String?,
    val status: ReportStatus,
    val isPostVisible: Boolean,
    val createdAt: Instant,
    val decidedAt: Instant?
) {
    companion object {
        // 쓴 사람이 지웠거나 탈퇴해 사라진 내용을 신고 기록으로 다시 볼 수 없게 비웁니다. 신고한 사람이 알아볼 수 있게 숨긴 글의 이름은 남깁니다.
        fun from(reportWithTarget: ReportWithTarget): MyReportResponse {
            val report = reportWithTarget.report
            val post = reportWithTarget.post
            val isPostGone = post.deletedAt != null || reportWithTarget.isPostWithdrawn
            val isPostVisible = !isPostGone && post.hiddenAt == null
            return MyReportResponse(
                id = report.id,
                targetType = report.targetType,
                postId = report.postId,
                commentId = report.commentId,
                subjectName = if (isPostGone) null else post.subjectName,
                content = if (isPostVisible) reportWithTarget.visibleComment?.content else null,
                reason = report.reason,
                detail = report.detail,
                status = report.status,
                isPostVisible = isPostVisible,
                createdAt = report.createdAt,
                decidedAt = report.decidedAt
            )
        }
    }
}
