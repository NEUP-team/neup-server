package com.neup.server.moderation

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface HiddenContentRepository : JpaRepository<HiddenContent, Long> {

    fun findByPostIdAndCommentId(postId: Long, commentId: Long?): HiddenContent?

    // 아직 줄이 없는 대상에 첫 신고가 몰려도 신고끼리 한 번에 하나씩 처리하게 합니다.
    @Query(
        value = "select 1 from pg_advisory_xact_lock($REPORT_LOCK_KEY, hashint8(cast(:targetId as bigint)))",
        nativeQuery = true
    )
    fun lockReportsOf(targetId: Long): Int

    // 운영자는 이 표를 먼저 잠그고 글이나 댓글을 고치므로, 신고도 같은 순서로 잠가 서로 기다리다 멈추지 않게 합니다.
    @Query(
        value = """
        select id from hidden_contents
        where post_id = :postId and comment_id is not distinct from cast(:commentId as bigint)
        for update
        """,
        nativeQuery = true
    )
    fun lockByTarget(postId: Long, commentId: Long?): Long?

    // 숨겼거나 내린 줄은 그대로 둡니다. 이미 기다리던 줄은 처음 들어온 시각을 남겨 오래된 것부터 볼 수 있게 합니다.
    @Modifying
    @Query(
        value = """
        insert into hidden_contents (
            target_type, post_id, comment_id, target_user_id,
            status, report_count, report_reasons, content_snapshot, created_at
        )
        values (
            :targetType, :postId, cast(:commentId as bigint), :targetUserId,
            'WAITING', :reportCount, :reportReasons, :contentSnapshot, :createdAt
        )
        on conflict (post_id, comment_id) do update
        set status = 'WAITING',
            report_count = excluded.report_count,
            report_reasons = excluded.report_reasons,
            content_snapshot = excluded.content_snapshot,
            created_at = case
                when hidden_contents.status = 'WAITING' then hidden_contents.created_at
                else excluded.created_at
            end
        where hidden_contents.status in ('WAITING', 'RESTORED')
        """,
        nativeQuery = true
    )
    fun addWaiting(
        targetType: String,
        postId: Long,
        commentId: Long?,
        targetUserId: Long,
        reportCount: Int,
        reportReasons: String,
        contentSnapshot: String,
        createdAt: Instant
    ): Int

    // 확인을 기다리거나 되살린 적이 있는 줄만 숨김으로 바꿔, 운영자가 내린 결정을 자동 숨김이 덮어쓰지 못합니다.
    @Modifying
    @Query(
        value = """
        insert into hidden_contents (
            target_type, post_id, comment_id, target_user_id,
            status, report_count, report_reasons, content_snapshot, created_at
        )
        values (
            :targetType, :postId, cast(:commentId as bigint), :targetUserId,
            'HIDDEN', :reportCount, :reportReasons, :contentSnapshot, :createdAt
        )
        on conflict (post_id, comment_id) do update
        set status = 'HIDDEN',
            report_count = excluded.report_count,
            report_reasons = excluded.report_reasons,
            content_snapshot = excluded.content_snapshot,
            created_at = excluded.created_at
        where hidden_contents.status in ('WAITING', 'RESTORED')
        """,
        nativeQuery = true
    )
    fun hide(
        targetType: String,
        postId: Long,
        commentId: Long?,
        targetUserId: Long,
        reportCount: Int,
        reportReasons: String,
        contentSnapshot: String,
        createdAt: Instant
    ): Int

    companion object {
        private const val REPORT_LOCK_KEY = 6821
    }
}
