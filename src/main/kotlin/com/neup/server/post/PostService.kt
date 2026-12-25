package com.neup.server.post

import com.neup.server.bookmark.BookmarkRepository
import com.neup.server.common.ApiException
import com.neup.server.common.CursorParser
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.thanks.ThanksId
import com.neup.server.thanks.ThanksRepository
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.data.domain.Limit
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

@Service
@EnableConfigurationProperties(PostProperties::class)
class PostService(
    private val postRepository: PostRepository,
    private val userRepository: UserRepository,
    private val thanksRepository: ThanksRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val rateLimiter: RateLimiter,
    private val properties: PostProperties,
    private val clock: Clock
) {

    @Transactional
    fun create(userId: Long, request: PostRequest): PostDetailResponse {
        // 같은 사람이 동시에 여러 번 보내도 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
        val author = userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (author.nickname == null) throw ApiException(ErrorCode.NICKNAME_REQUIRED)
        val now = clock.instant()
        val since = now.minus(POST_LIMIT_WINDOW)
        if (postRepository.countByAuthorIdAndCreatedAtAfter(userId, since) >= properties.maxPostsPerHour) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
        val post = Post(
            author = author,
            subjectName = request.subjectName.trim(),
            category = request.category,
            reason = request.reason.trim(),
            nextStep = nextStepOf(request),
            guides = guidesOf(request),
            hooks = request.hooks,
            createdAt = now
        )
        val savedPost = postRepository.save(post)
        return PostDetailResponse.from(savedPost, userId, false, false)
    }

    @Transactional
    fun edit(userId: Long, postId: Long, request: PostRequest): PostDetailResponse {
        checkChangeRateLimit(userId)
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        // 같은 글을 동시에 고쳐도 입문 자료·빠지는 포인트 줄이 섞이지 않게 글 줄을 잠근 뒤 바꿉니다.
        val post = postRepository.findWithHiddenByIdForUpdate(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        checkMine(post, userId)
        // 숨긴 뒤 내용을 바꾸면 운영자가 신고된 내용을 확인할 수 없으므로 되살릴 때까지 고치지 못하게 합니다.
        if (post.hiddenAt != null) throw ApiException(ErrorCode.POST_HIDDEN)
        post.edit(
            subjectName = request.subjectName.trim(),
            category = request.category,
            reason = request.reason.trim(),
            nextStep = nextStepOf(request),
            guides = guidesOf(request),
            hooks = request.hooks
        )
        return PostDetailResponse.from(post, userId, false, false)
    }

    // 덕분에 빠졌어요·댓글·담아 두기·새 소식은 지우지 않고 남겨, 실수나 남용으로 지운 글을 되돌리거나 신고를 확인할 수 있게 합니다.
    @Transactional
    fun delete(userId: Long, postId: Long) {
        checkChangeRateLimit(userId)
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        val post = postRepository.findWithHiddenByIdForUpdate(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        checkMine(post, userId)
        post.delete(clock.instant())
    }

    @Transactional(readOnly = true)
    fun getPage(category: PostCategory?, hook: PostHook?, page: Int, size: Int): PostPageResponse {
        val totalCount = postRepository.countPosts(category, hook)
        val totalPages = Math.ceilDiv(totalCount, size).toInt()
        // 있는 페이지만 조회해, 아주 큰 번호를 보내도 DB가 글을 끝까지 건너뛰며 읽지 않게 합니다.
        if (page > totalPages) return PostPageResponse(emptyList(), page, totalPages, totalCount)
        val posts = postRepository.findPage(category, hook, PageRequest.of(page - 1, size))
        val items = posts.map { post -> PostResponse.from(post) }
        return PostPageResponse(items, page, totalPages, totalCount)
    }

    @Transactional(readOnly = true)
    fun getMyPage(userId: Long, cursor: String?, size: Int): PostListResponse {
        val cursorId = CursorParser.parseId(cursor)
        // 토큰은 맞지만 사용자가 없으면(지워지거나 탈퇴한 계정) 내 정보와 같이 로그인부터 다시 하게 합니다.
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        val posts = postRepository.findPageWithHiddenByAuthorId(userId, cursorId, Limit.of(fetchSizeOf(size)))
        return toListResponse(posts, size)
    }

    // 소개한 사람 조회와 같은 기준으로, 보이는 글이 없는 사람은 없는 사람과 같게 404로 답합니다.
    @Transactional(readOnly = true)
    fun getUserPage(authorId: Long, cursor: String?, size: Int): PostListResponse {
        val cursorId = CursorParser.parseId(cursor)
        if (!postRepository.existsVisibleByAuthorId(authorId)) {
            throw ApiException(ErrorCode.USER_NOT_FOUND)
        }
        val posts = postRepository.findPageByAuthorId(authorId, cursorId, Limit.of(fetchSizeOf(size)))
        return toListResponse(posts, size)
    }

    @Transactional(readOnly = true)
    fun getDetail(postId: Long, viewerId: Long?): PostDetailResponse {
        val post = postRepository.findVisibleById(postId, viewerId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val isThanked = viewerId != null && thanksRepository.existsById(ThanksId(postId, viewerId))
        val isBookmarked = viewerId != null && bookmarkRepository.existsByPostIdAndUserId(postId, viewerId)
        return PostDetailResponse.from(post, viewerId, isThanked, isBookmarked)
    }

    @Transactional(readOnly = true)
    fun getRelatedPage(postId: Long, viewerId: Long?, cursor: String?, size: Int): PostListResponse {
        val relatedCursor = RelatedPostCursor.parse(cursor)
        val post = postRepository.findVisibleById(postId, viewerId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val hooks = post.hooks.toSet()
        if (hooks.isEmpty()) return PostListResponse(emptyList(), null)
        val ranks = postRepository.findRelatedRanks(
            postId = postId,
            hooks = hooks,
            viewerId = viewerId,
            cursorCount = relatedCursor?.sharedHookCount,
            cursorPostId = relatedCursor?.postId,
            limit = Limit.of(fetchSizeOf(size))
        )
        val pageRanks = ranks.take(size)
        val postsById = postRepository.findActiveByIds(pageRanks.map { rank -> rank.postId }).associateBy { it.id }
        val items = pageRanks.mapNotNull { rank -> postsById[rank.postId] }.map { PostResponse.from(it) }
        val nextCursor = if (ranks.size > size) cursorOf(pageRanks.last()) else null
        return PostListResponse(items, nextCursor)
    }

    private fun cursorOf(rank: RelatedPostRank): String =
        RelatedPostCursor(rank.sharedHookCount, rank.postId).toValue()

    private fun guidesOf(request: PostRequest): List<PostGuide> =
        request.guides.map { guide -> PostGuide(guide.kind, guide.title.trim(), guide.url) }

    private fun nextStepOf(request: PostRequest): String? = request.nextStep?.trim()?.ifEmpty { null }

    // 고치기·지우기를 반복해 글 목록·새 소식을 흔들지 못하게 사용자 단위로 막습니다.
    private fun checkChangeRateLimit(userId: Long) {
        if (!rateLimiter.tryAcquire("POST_CHANGE:$userId", properties.maxChangesPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    // 남의 숨긴 글은 지운 글과 같은 응답으로, 숨겨졌다는 것을 알리지 않습니다.
    private fun checkMine(post: Post, userId: Long) {
        if (post.author.id == userId) return
        throw ApiException(if (post.hiddenAt == null) ErrorCode.FORBIDDEN else ErrorCode.POST_NOT_FOUND)
    }

    // 한 개를 더 읽어 다음 페이지가 있는지 압니다.
    private fun fetchSizeOf(size: Int): Int = size + 1

    private fun toListResponse(posts: List<Post>, size: Int): PostListResponse {
        val pagePosts = posts.take(size)
        val nextCursor = if (posts.size > size) pagePosts.last().id.toString() else null
        val items = pagePosts.map { post -> PostResponse.from(post) }
        return PostListResponse(items, nextCursor)
    }

    companion object {
        private val POST_LIMIT_WINDOW = Duration.ofHours(1)
    }
}
