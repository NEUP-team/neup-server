package com.neup.server.report

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ReportRepository : JpaRepository<Report, Long> {

    fun countByReporterIdAndCreatedAtAfter(reporterId: Long, createdAt: Instant): Long

    fun existsByReporterIdAndTargetTypeAndPostId(reporterId: Long, targetType: ReportTargetType, postId: Long): Boolean

    fun existsByReporterIdAndTargetTypeAndCommentId(
        reporterId: Long,
        targetType: ReportTargetType,
        commentId: Long
    ): Boolean

    // 같은 사람이 동시에 여러 번 신고해도 한 줄만 남도록 고유 키 충돌을 DB가 걸러 냅니다.
    @Modifying
    @Query(
        value = """
        insert into reports (
            reporter_id, target_type, post_id, comment_id, target_user_id,
            reason, detail, content_snapshot, created_at
        )
        values (
            :reporterId, :targetType, :postId, cast(:commentId as bigint), cast(:targetUserId as bigint),
            :reason, cast(:detail as varchar), :contentSnapshot, :createdAt
        )
        on conflict do nothing
        """,
        nativeQuery = true
    )
    fun insertIfAbsent(
        reporterId: Long,
        targetType: String,
        postId: Long,
        commentId: Long?,
        targetUserId: Long?,
        reason: String,
        detail: String?,
        contentSnapshot: String,
        createdAt: Instant
    ): Int
}
