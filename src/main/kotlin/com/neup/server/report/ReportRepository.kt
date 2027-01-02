package com.neup.server.report

import org.springframework.data.domain.Limit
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

    // 댓글은 지우면 줄이 없어지고, 숨겼거나 쓴 사람이 탈퇴했으면 내용을 보여 주지 않으므로 볼 수 있는 댓글만 붙입니다.
    @Query(
        """
        select new com.neup.server.report.ReportWithTarget(
            r, p, case when pa.withdrawnAt is null then false else true end, c
        )
        from Report r
        join Post p on p.id = r.postId
        join p.author pa
        left join Comment c on c.id = r.commentId and c.hiddenAt is null
            and exists (select 1 from User u where u.id = c.author.id and u.withdrawnAt is null)
        where r.reporterId = :reporterId
          and (:cursor is null or r.id < :cursor)
        order by r.id desc
        """
    )
    fun findPageByReporterId(reporterId: Long, cursor: Long?, limit: Limit): List<ReportWithTarget>

    // 같은 사람이 동시에 여러 번 신고해도 한 줄만 남도록 고유 키 충돌을 DB가 걸러 냅니다.
    @Modifying
    @Query(
        value = """
        insert into reports (
            reporter_id, target_type, post_id, comment_id, target_user_id,
            reason, detail, content_snapshot, is_counted, created_at
        )
        values (
            :reporterId, :targetType, :postId, cast(:commentId as bigint), cast(:targetUserId as bigint),
            :reason, cast(:detail as varchar), :contentSnapshot, :isCounted, :createdAt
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
        isCounted: Boolean,
        createdAt: Instant
    ): Int

    // 되살린 글이 이미 확인한 신고 때문에 바로 다시 숨겨지지 않게, 마지막으로 결정한 뒤의 신고만 셉니다.
    @Query(
        """
        select new com.neup.server.report.ReportReasonCount(
            r.reason, count(r), sum(case when r.isCounted = true then 1L else 0L end)
        )
        from Report r
        where r.targetType = :targetType
          and r.postId = :postId
          and (:commentId is null or r.commentId = :commentId)
          and r.createdAt > :after
        group by r.reason
        """
    )
    fun countReasons(
        targetType: ReportTargetType,
        postId: Long,
        commentId: Long?,
        after: Instant
    ): List<ReportReasonCount>
}
