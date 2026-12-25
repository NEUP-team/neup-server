package com.neup.server.moderation

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface HiddenContentRepository : JpaRepository<HiddenContent, Long> {

    fun findByPostIdAndCommentId(postId: Long, commentId: Long?): HiddenContent?

    // 되살린 적이 있는 줄만 다시 숨김으로 바꿔, 운영자가 내린 결정을 자동 숨김이 덮어쓰지 못합니다.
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
        where hidden_contents.status = 'RESTORED'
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
}
