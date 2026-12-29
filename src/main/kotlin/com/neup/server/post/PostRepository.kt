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

// 이름은 띄어쓰기를 빼고 비교합니다. 빠진 이유는 띄어쓰기를 빼면 "좋아 이유"가 "아이유"에 맞게 되어 그대로 비교합니다.
private const val SEARCH_NAME = "lower(translate(p.subject_name, ' \u00A0\u3000', ''))"
private const val NAME_MATCHES = "strpos(t.name, w.word) > 0"

// 한 글자는 빠진 이유 대부분에 들어 있어 이름에서만 찾습니다.
private const val REASON_MATCHES = "char_length(w.word) > 1 and strpos(t.reason, w.word) > 0"
private const val SEARCH_WORDS = "unnest(cast(:words as text[])) as w(word)"

// 검색어에 맞은 종류와 포인트입니다. labelWords와 labels는 같은 자리끼리 짝입니다.
private const val SEARCH_LABELS = "unnest(cast(:labelWords as text[]), cast(:labels as text[])) as l(word, label)"

// 글이 많아도 시간 제한을 넘지 않게, 맞은 포인트는 글별로 한 번에 세어 붙이고(lh)
// 단어마다 글자를 다시 바꾸지 않게 offset 0으로 글마다 한 번만 바꿔 둡니다(t).
private const val SEARCH_POSTS = """
    posts p
    left join (
        select h.post_id, count(*) as word_count
        from post_hooks h join $SEARCH_LABELS on l.label = h.hook
        group by h.post_id
    ) lh on lh.post_id = p.id
    cross join lateral (select $SEARCH_NAME as name, lower(p.reason) as reason offset 0) t
"""
private const val SEARCH_CONDITION = """
    p.deleted_at is null and p.hidden_at is null
    and exists (select 1 from users u where u.id = p.author_id and u.withdrawn_at is null)
    and (cast(:category as text) is null or p.category = :category)
    and (cardinality(cast(:hooks as text[])) = 0
        or p.id in (
            select h.post_id from post_hooks h
            where h.hook = any(cast(:hooks as text[]))
            group by h.post_id
            having count(*) = cardinality(cast(:hooks as text[]))
        ))
    and (p.category = any(cast(:labels as text[]))
        or lh.post_id is not null
        or exists (select 1 from $SEARCH_WORDS where $NAME_MATCHES or ($REASON_MATCHES)))
"""

// 글마다 포인트를 세면 글이 많을 때 느려, 맞는 포인트를 글별로 한 번에 셉니다.
private const val POST_IDS_WITH_ALL_HOOKS = """
    select q.id from Post q join q.hooks h
    where h in :hooks
    group by q.id
    having count(h) = :hookCount
"""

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
          and (:hookCount = 0 or p.id in ($POST_IDS_WITH_ALL_HOOKS))
        order by p.id desc
        """
    )
    fun findPage(category: PostCategory?, hooks: Set<PostHook>, hookCount: Long, pageable: Pageable): List<Post>

    // 조건에 맞는 글을 모두 세므로 목록 조회와 같이 시간을 제한합니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        """
        select count(p) from Post p
        where p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
          and (:category is null or p.category = :category)
          and (:hookCount = 0 or p.id in ($POST_IDS_WITH_ALL_HOOKS))
        """
    )
    fun countPosts(category: PostCategory?, hooks: Set<PostHook>, hookCount: Long): Long

    // 글마다 글자를 비교하므로, 글이 많아져도 DB를 오래 붙잡지 못하게 시간을 제한합니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(value = "select count(*) from $SEARCH_POSTS where $SEARCH_CONDITION", nativeQuery = true)
    fun countSearched(
        words: Array<String>,
        labelWords: Array<String>,
        labels: Array<String>,
        category: String?,
        hooks: Array<String>
    ): Long

    // 이름과 빠진 이유를 합쳐 맞은 단어가 많은 글, 이름에 맞은 단어가 많은 글, 이름이 검색어에 가까운(짧은) 글,
    // 빠진 이유에 맞은 단어가 많은 글, 최신 글 순서입니다. 종류나 포인트에만 맞은 글은 그 뒤에 맞은 단어가 많은 순서로 둡니다.
    @QueryHints(QueryHint(name = "jakarta.persistence.query.timeout", value = "3000"))
    @Query(
        value = """
        select p.id from $SEARCH_POSTS
        cross join lateral (
            select count(*) filter (where $NAME_MATCHES or ($REASON_MATCHES)) as word_count,
                   count(*) filter (where $NAME_MATCHES) as name_count,
                   count(*) filter (where $REASON_MATCHES) as reason_count
            from $SEARCH_WORDS
        ) m
        where $SEARCH_CONDITION
        order by m.word_count desc,
                 m.name_count desc,
                 case when m.name_count > 0 then char_length(t.name) end,
                 m.reason_count desc,
                 case when m.word_count = 0 then
                     coalesce(lh.word_count, 0) + (select count(*) from $SEARCH_LABELS where l.label = p.category)
                 end desc,
                 p.id desc
        limit :limit offset :offset
        """,
        nativeQuery = true
    )
    fun findSearchedIds(
        words: Array<String>,
        labelWords: Array<String>,
        labels: Array<String>,
        category: String?,
        hooks: Array<String>,
        limit: Int,
        offset: Long
    ): List<Long>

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
        select new com.neup.server.post.CommentTarget(p.author.id, p.subjectName, p.reason) from Post p
        where p.id = :postId
          and p.deletedAt is null and p.hiddenAt is null and p.author.withdrawnAt is null
        """
    )
    fun findCommentTargetById(postId: Long): CommentTarget?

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
