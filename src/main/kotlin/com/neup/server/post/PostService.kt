package com.neup.server.post

import com.neup.server.bookmark.BookmarkRepository
import com.neup.server.common.ApiException
import com.neup.server.common.CursorParser
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.moderation.CheckTarget
import com.neup.server.moderation.CheckedContent
import com.neup.server.moderation.ContentCheckStore
import com.neup.server.moderation.ContentHider
import com.neup.server.sanction.SanctionService
import com.neup.server.thanks.ThanksId
import com.neup.server.thanks.ThanksRepository
import com.neup.server.user.User
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.data.domain.Limit
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.text.Normalizer
import java.time.Clock
import java.time.Duration

@Service
@EnableConfigurationProperties(PostProperties::class)
class PostService(
    private val postRepository: PostRepository,
    private val userRepository: UserRepository,
    private val thanksRepository: ThanksRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val postResponseAssembler: PostResponseAssembler,
    private val contentCheckStore: ContentCheckStore,
    private val contentHider: ContentHider,
    private val sanctionService: SanctionService,
    private val rateLimiter: RateLimiter,
    private val properties: PostProperties,
    private val clock: Clock
) {

    // 어차피 저장하지 못할 글로 검사 한도와 비용을 쓰지 않게 먼저 확인합니다. 저장할 때 잠그고 다시 확인합니다.
    @Transactional(readOnly = true)
    fun checkCanCreate(userId: Long) {
        val author = userRepository.findByIdAndWithdrawnAtIsNull(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        checkAuthor(author)
    }

    @Transactional
    fun create(userId: Long, request: PostRequest, checked: CheckedContent): PostDetailResponse {
        // 같은 사람이 동시에 여러 번 보내도 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
        val author = userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        checkAuthor(author)
        val post = Post(
            author = author,
            subjectName = searchableTextOf(request.subjectName),
            category = request.category,
            reason = searchableTextOf(request.reason),
            nextStep = nextStepOf(request),
            guides = guidesOf(request),
            hooks = request.hooks,
            createdAt = clock.instant()
        )
        val savedPost = postRepository.save(post)
        saveFlag(savedPost.id, checked)
        return PostDetailResponse.from(savedPost, userId, false, false, false)
    }

    // 고칠 수 있는지 먼저 확인하고, 검사할 글자와 링크가 바뀌었는지 비교할 지금 내용을 돌려줍니다.
    @Transactional
    fun findContentToEdit(userId: Long, postId: Long): PostContent {
        checkChangeRateLimit(userId)
        val post = findPostToEdit(userId, postId)
        val texts = PostTexts.of(post.subjectName, post.reason, post.nextStep, post.guides.map { it.title })
        return PostContent(texts = texts, links = post.guides.map { it.url })
    }

    @Transactional
    fun edit(userId: Long, postId: Long, request: PostRequest, checked: CheckedContent): PostDetailResponse {
        val post = findPostToEdit(userId, postId)
        post.edit(
            subjectName = searchableTextOf(request.subjectName),
            category = request.category,
            reason = searchableTextOf(request.reason),
            nextStep = nextStepOf(request),
            guides = guidesOf(request),
            hooks = request.hooks,
            editedAt = clock.instant()
        )
        saveFlag(post.id, checked)
        return PostDetailResponse.from(post, userId, false, false, false)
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
    fun getPage(
        category: PostCategory?,
        hooks: Set<PostHook>,
        viewerId: Long?,
        page: Int,
        size: Int
    ): PostPageResponse {
        val hookCount = hooks.size.toLong()
        return toPageResponse(postRepository.countPosts(category, hooks, hookCount), viewerId, page, size) {
            postRepository.findPage(category, hooks, hookCount, PageRequest.of(page - 1, size))
        }
    }

    @Transactional(readOnly = true)
    fun search(
        keyword: String,
        category: PostCategory?,
        hooks: Set<PostHook>,
        viewerId: Long?,
        page: Int,
        size: Int
    ): PostPageResponse {
        val searchWords = PostSearchWords.of(keyword)
        if (searchWords.isEmpty()) throw ApiException(ErrorCode.INVALID_REQUEST)
        val searchLabels = PostSearchLabel.of(searchWords)
        val words = searchWords.toTypedArray()
        val labelWords = searchLabels.map { it.word }.toTypedArray()
        val labels = searchLabels.map { it.value }.toTypedArray()
        val hookNames = hooks.map { it.name }.toTypedArray()
        val totalCount = postRepository.countSearched(words, labelWords, labels, category?.name, hookNames)
        return toPageResponse(totalCount, viewerId, page, size) {
            val offset = (page - 1L) * size
            val postIds = postRepository.findSearchedIds(
                words = words,
                labelWords = labelWords,
                labels = labels,
                category = category?.name,
                hooks = hookNames,
                limit = size,
                offset = offset
            )
            val postsById = postRepository.findActiveByIds(postIds).associateBy { it.id }
            postIds.mapNotNull { postsById[it] }
        }
    }

    @Transactional(readOnly = true)
    fun getMyPage(userId: Long, cursor: String?, size: Int): PostListResponse {
        val cursorId = CursorParser.parseId(cursor)
        // 토큰은 맞지만 사용자가 없으면(지워지거나 탈퇴한 계정) 내 정보와 같이 로그인부터 다시 하게 합니다.
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        val posts = postRepository.findPageWithHiddenByAuthorId(userId, cursorId, Limit.of(fetchSizeOf(size)))
        return toListResponse(posts, userId, size)
    }

    // 소개한 사람 조회와 같은 기준으로, 보이는 글이 없는 사람은 없는 사람과 같게 404로 답합니다.
    @Transactional(readOnly = true)
    fun getUserPage(authorId: Long, viewerId: Long?, cursor: String?, size: Int): PostListResponse {
        val cursorId = CursorParser.parseId(cursor)
        if (!postRepository.existsVisibleByAuthorId(authorId)) {
            throw ApiException(ErrorCode.USER_NOT_FOUND)
        }
        val posts = postRepository.findPageByAuthorId(authorId, cursorId, Limit.of(fetchSizeOf(size)))
        return toListResponse(posts, viewerId, size)
    }

    @Transactional(readOnly = true)
    fun getDetail(postId: Long, viewerId: Long?): PostDetailResponse {
        val post = postRepository.findVisibleById(postId, viewerId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val isThanked = viewerId != null && thanksRepository.existsById(ThanksId(postId, viewerId))
        val isBookmarked = viewerId != null && bookmarkRepository.existsByPostIdAndUserId(postId, viewerId)
        val isUnderReview = post.hiddenAt != null && contentHider.isPostUnderReview(postId)
        return PostDetailResponse.from(post, viewerId, isThanked, isBookmarked, isUnderReview)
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
        val pagePosts = pageRanks.mapNotNull { rank -> postsById[rank.postId] }
        val items = postResponseAssembler.assemble(pagePosts, viewerId)
        val nextCursor = if (ranks.size > size) cursorOf(pageRanks.last()) else null
        return PostListResponse(items, nextCursor)
    }

    private fun cursorOf(rank: RelatedPostRank): String =
        RelatedPostCursor(rank.sharedHookCount, rank.postId).toValue()

    private fun checkAuthor(author: User) {
        if (author.nickname == null) throw ApiException(ErrorCode.NICKNAME_REQUIRED)
        sanctionService.checkCanWrite(author.id)
        val since = clock.instant().minus(POST_LIMIT_WINDOW)
        if (postRepository.countByAuthorIdAndCreatedAtAfter(author.id, since) >= properties.maxPostsPerHour) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    private fun findPostToEdit(userId: Long, postId: Long): Post {
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        sanctionService.checkCanWrite(userId)
        // 같은 글을 동시에 고쳐도 입문 자료·빠지는 포인트 줄이 섞이지 않게 글 줄을 잠근 뒤 바꿉니다.
        val post = postRepository.findWithHiddenByIdForUpdate(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        checkMine(post, userId)
        // 숨긴 뒤 내용을 바꾸면 운영자가 신고된 내용을 확인할 수 없으므로 되살릴 때까지 고치지 못하게 합니다.
        if (post.hiddenAt != null) throw ApiException(ErrorCode.POST_HIDDEN)
        return post
    }

    private fun saveFlag(postId: Long, checked: CheckedContent) {
        val flag = checked.flag ?: return
        contentCheckStore.saveFlag(CheckTarget.POST, postId, null, flag)
    }

    private fun guidesOf(request: PostRequest): List<PostGuide> =
        request.guides.map { guide -> PostGuide(guide.kind, guide.title.trim(), guide.url) }

    // 자모가 풀린 한글은 보기에는 같아도 검색에 걸리지 않으므로 합쳐서 저장합니다. 드물게 더 길어지는 글자는 저장할 수 있는 길이를 넘을 수 있어 그대로 둡니다.
    private fun searchableTextOf(text: String): String {
        val trimmed = text.trim()
        val composed = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
        return if (composed.length > trimmed.length) trimmed else composed
    }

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

    private fun toPageResponse(
        totalCount: Long,
        viewerId: Long?,
        page: Int,
        size: Int,
        findPosts: () -> List<Post>
    ): PostPageResponse {
        val totalPages = Math.ceilDiv(totalCount, size).toInt()
        // 있는 페이지만 조회해, 아주 큰 번호를 보내도 DB가 글을 끝까지 건너뛰며 읽지 않게 합니다.
        if (page > totalPages) return PostPageResponse(emptyList(), page, totalPages, totalCount)
        val items = postResponseAssembler.assemble(findPosts(), viewerId)
        return PostPageResponse(items, page, totalPages, totalCount)
    }

    private fun toListResponse(posts: List<Post>, viewerId: Long?, size: Int): PostListResponse {
        val pagePosts = posts.take(size)
        val nextCursor = if (posts.size > size) pagePosts.last().id.toString() else null
        val items = postResponseAssembler.assemble(pagePosts, viewerId)
        return PostListResponse(items, nextCursor)
    }

    companion object {
        private val POST_LIMIT_WINDOW = Duration.ofHours(1)
    }
}
