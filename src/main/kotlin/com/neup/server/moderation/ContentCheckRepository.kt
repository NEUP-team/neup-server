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
    fun addUserAiCheck(userId: Long, usedOn: LocalDate, maxChecks: Int): Int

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
    fun addAiCheck(usedOn: LocalDate, maxChecks: Int): Int

    @Modifying
    @Query(
        value = """
        insert into link_check_user_usages as usage (user_id, used_on, links)
        select :userId, :usedOn, :links where :links <= :maxLinks
        on conflict (user_id, used_on) do update set links = usage.links + excluded.links
        where usage.links + excluded.links <= :maxLinks
        """,
        nativeQuery = true
    )
    fun addUserLinks(userId: Long, usedOn: LocalDate, links: Int, maxLinks: Int): Int

    @Modifying
    @Query(
        value = """
        insert into link_check_usages as usage (used_on, links)
        select :usedOn, :links where :links <= :maxLinks
        on conflict (used_on) do update set links = usage.links + excluded.links
        where usage.links + excluded.links <= :maxLinks
        """,
        nativeQuery = true
    )
    fun addLinks(usedOn: LocalDate, links: Int, maxLinks: Int): Int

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
    // 아직 확인하지 않았으면 앞 이유도 남겨, 다른 이유로 한 번 더 걸리게 고쳐 앞 이유를 지우지 못하게 합니다.
    @Modifying
    @Query(
        value = """
        insert into flagged_contents as flagged (
            target_type, post_id, comment_id, is_fully_checked, reasons, content_snapshot, created_at
        )
        values (
            :targetType, :postId, cast(:commentId as bigint), :isFullyChecked, :reasons, :contentSnapshot, :createdAt
        )
        on conflict (post_id, comment_id) do update
        set status = 'WAITING',
            is_fully_checked = excluded.is_fully_checked and (flagged.status <> 'WAITING' or flagged.is_fully_checked),
            reasons = case
                when flagged.status <> 'WAITING' then excluded.reasons
                else (
                    select left(string_agg(merged.reason, ', ' order by merged.position), 500)
                    from (
                        select item.reason, min(item.position) as position
                        from unnest(string_to_array(excluded.reasons || ', ' || flagged.reasons, ', '))
                            with ordinality as item(reason, position)
                        group by item.reason
                    ) as merged
                )
            end,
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
    fun deleteUserAiChecksBefore(usedBefore: LocalDate): Int

    @Modifying
    @Query(value = "delete from link_check_user_usages where used_on < :usedBefore", nativeQuery = true)
    fun deleteUserLinksBefore(usedBefore: LocalDate): Int
}
