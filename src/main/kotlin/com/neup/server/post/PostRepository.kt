package com.neup.server.post

import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import org.springframework.data.domain.Limit
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.jpa.repository.QueryHints
import java.time.Instant

interface PostRepository : JpaRepository<Post, Long> {

    fun countByAuthorIdAndCreatedAtAfter(authorId: Long, createdAt: Instant): Long

    @Query(
        """
        select count(p) > 0 from Post p
        where p.author.id = :authorId
          and p.author.withdrawnAt is null
          and p.deletedAt is null and p.hiddenAt is null
        """
    )
    fun existsVisibleByAuthorId(authorId: Long): Boolean

    // 숨긴 글은 쓴 사람에게만 보입니다.
    @Query(
        """
        select p from Post p
        where p.id = :postId
          and p.deletedAt is null
          and p.author.withdrawnAt is null
          and (p.hiddenAt is null or p.author.id = :viewerId)
        """
    )
    fun findVisibleById(postId: Long, viewerId: Long?): Post?

    // 쓴 사람을 조인하면 그 사람의 줄까지 잠가 서로 기다릴 수 있으므로, 탈퇴했는지는 하위 쿼리로 확인합니다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        select p from Post p
        where p.id = :postId
          and p.deletedAt is null
          and exists (select 1 from User u where u.id = p.author.id and u.withdrawnAt is null)
        """
    )
    fun findWithHiddenByIdForUpdate(postId: Long): Post?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        select p from Post p
        where p.id = :postId
          and p.deletedAt is null and p.hiddenAt is null
          and exists (select 1 from User u where u.id = p.author.id and u.withdrawnAt is null)
        """
    )
    fun findActiveByIdForUpdate(postId: Long): Post?

    // 뒤 페이지일수록 앞의 글을 건너뛰며 읽으므로, 글이 많아져도 DB를 오래 붙잡지 못하게 시간을 제한합니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        """
        select p from Post p
        where p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
          and (:category is null or p.category = :category)
          and (:hook is null or :hook member of p.hooks)
        order by p.id desc
        """
    )
    fun findPage(category: PostCategory?, hook: PostHook?, pageable: Pageable): List<Post>

    // 조건에 맞는 글을 모두 세므로 목록 조회와 같이 시간을 제한합니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        """
        select count(p) from Post p
        where p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
          and (:category is null or p.category = :category)
          and (:hook is null or :hook member of p.hooks)
        """
    )
    fun countPosts(category: PostCategory?, hook: PostHook?): Long

    @Query(
        """
        select p from Post p
        where p.author.id = :authorId
          and p.deletedAt is null and p.hiddenAt is null
          and (:cursor is null or p.id < :cursor)
        order by p.id desc
        """
    )
    fun findPageByAuthorId(authorId: Long, cursor: Long?, limit: Limit): List<Post>

    @Query(
        """
        select p from Post p
        where p.author.id = :authorId
          and p.deletedAt is null
          and (:cursor is null or p.id < :cursor)
        order by p.id desc
        """
    )
    fun findPageWithHiddenByAuthorId(authorId: Long, cursor: Long?, limit: Limit): List<Post>

    // 겹치는 글을 모두 세어야 순서를 알 수 있어, 글이 많아져도 DB를 오래 붙잡지 못하게 시간을 제한합니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        """
        select new com.neup.server.post.RelatedPostRank(p.id, count(h))
        from Post p join p.hooks h
        where h in :hooks
          and p.id <> :postId
          and p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
          and (:viewerId is null or p.author.id <> :viewerId)
        group by p.id
        having :cursorCount is null
          or count(h) < :cursorCount
          or (count(h) = :cursorCount and p.id < :cursorPostId)
        order by count(h) desc, p.id desc
        """
    )
    fun findRelatedRanks(
        postId: Long,
        hooks: Set<PostHook>,
        viewerId: Long?,
        cursorCount: Long?,
        cursorPostId: Long?,
        limit: Limit
    ): List<RelatedPostRank>

    @Query(
        """
        select p from Post p
        where p.id in :postIds
          and p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
        """
    )
    fun findActiveByIds(postIds: List<Long>): List<Post>

    // 두 숫자를 한 쿼리로 읽어 글 수와 합계가 서로 다른 시점의 값이 되지 않게 합니다.
    @Query(
        """
        select new com.neup.server.post.PostStats(count(p), coalesce(sum(p.thanksCount), 0))
        from Post p
        where p.author.id = :authorId
          and p.deletedAt is null
        """
    )
    fun findStatsWithHiddenByAuthorId(authorId: Long): PostStats

    // 그 사람의 글을 모두 세므로, 글이 아주 많은 사람을 반복해 조회해도 DB를 오래 붙잡지 못하게 시간을 제한합니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        """
        select new com.neup.server.post.PostHookCount(h, count(p), max(p.id))
        from Post p join p.hooks h
        where p.author.id = :authorId
          and p.deletedAt is null and p.hiddenAt is null
        group by h
        """
    )
    fun findHookCountsByAuthorId(authorId: Long): List<PostHookCount>

    @Query(
        """
        select p.author.id from Post p
        where p.id = :postId
          and p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
        """
    )
    fun findAuthorIdById(postId: Long): Long?

    @Query(
        """
        select p.thanksCount from Post p
        where p.id = :postId
          and p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
        """
    )
    fun findThanksCountById(postId: Long): Int?

    // 읽고 더해 쓰면 동시 요청에 수가 어긋나므로 DB에서 한 번에 더합니다.
    @Modifying
    @Query("update Post p set p.thanksCount = p.thanksCount + :delta where p.id = :postId")
    fun addThanksCount(postId: Long, delta: Int): Int

    @Modifying
    @Query("update Post p set p.commentCount = p.commentCount + :delta where p.id = :postId")
    fun addCommentCount(postId: Long, delta: Int): Int

    // 여러 글의 수를 함께 바꾸므로, 두 사람이 동시에 탈퇴해도 서로 기다리지 않게 늘 글 번호 순서로 잠급니다.
    @Query(
        value = """
        select count(*) from (
            select 1 from posts
            where id in (
                select post_id from post_thanks where user_id = :userId
                union
                select post_id from post_comments where author_id = :userId and hidden_at is null
            )
            order by id
            for no key update
        ) locked
        """,
        nativeQuery = true
    )
    fun lockAllReactedByUserId(userId: Long): Long

    // 신고로 숨긴 댓글은 숨길 때 이미 댓글 수에서 뺐으므로 세지 않습니다.
    @Modifying
    @Query(
        value = """
        update posts p
        set thanks_count = p.thanks_count + :sign * r.thanks_count,
            comment_count = p.comment_count + :sign * r.comment_count
        from (
            select post_id, sum(thanks)::int as thanks_count, sum(comments)::int as comment_count
            from (
                select post_id, 1 as thanks, 0 as comments from post_thanks where user_id = :userId
                union all
                select post_id, 0, 1 from post_comments where author_id = :userId and hidden_at is null
            ) reacted
            group by post_id
        ) r
        where p.id = r.post_id
        """,
        nativeQuery = true
    )
    fun addCountsReactedByUserId(userId: Long, sign: Int): Int
}
