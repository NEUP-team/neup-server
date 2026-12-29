package com.neup.server.moderation

import com.neup.server.user.User
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import java.time.Instant
import java.time.LocalDate

interface ContentCheckRepository : Repository<User, Long> {

    // 동시에 여러 번 보내도 한도를 넘지 않게, 세는 것과 한도 확인을 한 문장에서 합니다. 넘으면 0을 돌려줍니다.
    @Modifying
    @Query(
        value = """
        insert into content_check_user_usages as usage (user_id, used_on, units)
        values (:userId, :usedOn, :units)
        on conflict (user_id, used_on) do update set units = usage.units + excluded.units
        where usage.units + excluded.units <= :maxUnits
        """,
        nativeQuery = true
    )
    fun addUserUnits(userId: Long, usedOn: LocalDate, units: Int, maxUnits: Int): Int

    @Modifying
    @Query(
        value = """
        insert into google_check_usages as usage (used_on, units)
        values (:usedOn, :units)
        on conflict (used_on) do update set units = usage.units + excluded.units
        where usage.units + excluded.units <= :maxUnits
        """,
        nativeQuery = true
    )
    fun addGoogleUnits(usedOn: LocalDate, units: Int, maxUnits: Int): Int

    @Modifying
    @Query(
        value = """
        insert into bashing_check_user_usages as usage (user_id, used_on, checks)
        select :userId, :usedOn, 1 where :maxChecks > 0
        on conflict (user_id, used_on) do update set checks = usage.checks + 1
        where usage.checks < :maxChecks
        """,
        nativeQuery = true
    )
    fun addUserBashingCheck(userId: Long, usedOn: LocalDate, maxChecks: Int): Int

    @Modifying
    @Query(
        value = """
        insert into bashing_check_usages as usage (used_on, checks)
        select :usedOn, 1 where :maxChecks > 0
        on conflict (used_on) do update set checks = usage.checks + 1
        where usage.checks < :maxChecks
        """,
        nativeQuery = true
    )
    fun addBashingCheck(usedOn: LocalDate, maxChecks: Int): Int

    @Modifying
    @Query(
        value = """
        insert into blocked_contents (user_id, target_type, reasons, content, created_at)
        values (:userId, :targetType, :reasons, :content, :createdAt)
        """,
        nativeQuery = true
    )
    fun insertBlocked(userId: Long, targetType: String, reasons: String, content: String, createdAt: Instant): Int

    // 확인한 글을 고쳐 다시 걸리면 새 내용으로 다시 확인하게 합니다.
    @Modifying
    @Query(
        value = """
        insert into flagged_contents (
            target_type, post_id, comment_id, is_fully_checked, reasons, content_snapshot, created_at
        )
        values (
            :targetType, :postId, cast(:commentId as bigint), :isFullyChecked, :reasons, :contentSnapshot, :createdAt
        )
        on conflict (post_id, comment_id) do update
        set status = 'WAITING',
            is_fully_checked = excluded.is_fully_checked,
            reasons = excluded.reasons,
            content_snapshot = excluded.content_snapshot,
            created_at = excluded.created_at
        """,
        nativeQuery = true
    )
    fun flag(
        targetType: String,
        postId: Long,
        commentId: Long?,
        isFullyChecked: Boolean,
        reasons: String,
        contentSnapshot: String,
        createdAt: Instant
    ): Int

    @Modifying
    @Query(value = "delete from blocked_contents where created_at <= :createdBefore", nativeQuery = true)
    fun deleteBlockedBefore(createdBefore: Instant): Int

    @Modifying
    @Query(value = "delete from content_check_user_usages where used_on < :usedBefore", nativeQuery = true)
    fun deleteUserUsagesBefore(usedBefore: LocalDate): Int

    @Modifying
    @Query(value = "delete from bashing_check_user_usages where used_on < :usedBefore", nativeQuery = true)
    fun deleteUserBashingChecksBefore(usedBefore: LocalDate): Int
}
