package com.neup.server.purge

import com.neup.server.user.User
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import java.time.Instant

interface PurgeRepository : Repository<User, Long> {

    // 두 서버가 서로의 글과 반응을 함께 지우다 맞물려 멈추지 않게, 완전 삭제는 한 번에 하나씩만 합니다.
    @Query(value = "select 1 from pg_advisory_xact_lock($PURGE_LOCK_KEY)", nativeQuery = true)
    fun lockPurge(): Int

    @Query(
        value = """
        select u.id from users u
        where u.withdrawn_at <= :withdrawnBefore and not $HAS_CONTENT_IN_REVIEW
        order by u.withdrawn_at
        limit :maxCount
        """,
        nativeQuery = true
    )
    fun findExpiredUserIds(withdrawnBefore: Instant, maxCount: Int): List<Long>

    @Query(
        value = """
        select u.id from users u
        where u.id = :userId and u.withdrawn_at <= :withdrawnBefore and not $HAS_CONTENT_IN_REVIEW
        for update
        """,
        nativeQuery = true
    )
    fun lockExpiredUser(userId: Long, withdrawnBefore: Instant): Long?

    // 다른 사람의 탈퇴·신고 숨김과 같은 순서(댓글, 글)로 잠가야 서로 기다리다 멈추지 않습니다.
    @Query(
        value = """
        select count(*) from (
            select 1 from post_comments
            where author_id = :userId or post_id in (select id from posts where author_id = :userId)
            order by id
            for update
        ) locked
        """,
        nativeQuery = true
    )
    fun lockCommentsRelatedToUser(userId: Long): Long

    @Query(
        value = """
        select count(*) from (
            select 1 from posts where author_id = :userId order by id for update
        ) locked
        """,
        nativeQuery = true
    )
    fun lockPostsByAuthorId(userId: Long): Long

    @Modifying
    @Query(
        value = "update reports set reporter_id = null, detail = null where reporter_id = :userId",
        nativeQuery = true
    )
    fun anonymizeReportsByReporterId(userId: Long): Int

    // 댓글 신고 기록은 댓글과 외래 키로 이어져 있지 않아 함께 지워지지 않으므로 따로 지웁니다.
    @Modifying
    @Query(
        value = "delete from reports where target_type = 'COMMENT' and target_user_id = :userId",
        nativeQuery = true
    )
    fun deleteCommentReportsByTargetUserId(userId: Long): Int

    @Modifying
    @Query(
        value = """
        delete from hidden_contents
        where target_type = 'COMMENT'
          and (target_user_id = :userId or comment_id in (select id from post_comments where author_id = :userId))
        """,
        nativeQuery = true
    )
    fun deleteHiddenCommentsByAuthorId(userId: Long): Int

    // 쓴 글·댓글·반응·담아 둔 것·새 소식·로그인 토큰은 외래 키로 함께 지워집니다.
    @Modifying
    @Query(value = "delete from users where id = :userId", nativeQuery = true)
    fun deleteUser(userId: Long): Int

    @Query(
        value = """
        select p.id from posts p
        where p.deleted_at <= :deletedBefore
          and not exists (select 1 from hidden_contents h where h.post_id = p.id and h.status = 'HIDDEN')
        order by p.deleted_at
        limit :maxCount
        """,
        nativeQuery = true
    )
    fun findExpiredPostIds(deletedBefore: Instant, maxCount: Int): List<Long>

    @Query(
        value = """
        select count(*) from (
            select 1 from post_comments where post_id = :postId order by id for update
        ) locked
        """,
        nativeQuery = true
    )
    fun lockCommentsByPostId(postId: Long): Long

    // 달린 댓글·반응·담아 두기·새 소식·신고 기록은 외래 키로 함께 지워집니다.
    @Modifying
    @Query(
        value = """
        delete from posts p
        where p.id = :postId
          and p.deleted_at <= :deletedBefore
          and not exists (select 1 from hidden_contents h where h.post_id = p.id and h.status = 'HIDDEN')
        """,
        nativeQuery = true
    )
    fun deleteExpiredPost(postId: Long, deletedBefore: Instant): Int

    companion object {
        private const val PURGE_LOCK_KEY = 6820
        private const val HAS_CONTENT_IN_REVIEW = """(
            exists (
                select 1 from hidden_contents h join posts p on p.id = h.post_id
                where h.status = 'HIDDEN' and p.author_id = u.id
            )
            or exists (
                select 1 from hidden_contents h join post_comments c on c.id = h.comment_id
                where h.status = 'HIDDEN' and c.author_id = u.id
            )
        )"""
    }
}
