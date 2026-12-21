package com.neup.server.post

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.thanks.ThanksId
import com.neup.server.thanks.ThanksRepository
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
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
    private val properties: PostProperties,
    private val clock: Clock
) {

    @Transactional
    fun create(userId: Long, request: CreatePostRequest): PostDetailResponse {
        // 같은 사람이 동시에 여러 번 보내도 한도를 넘지 않게 사용자 줄을 잠근 뒤 셉니다.
        val author = userRepository.findByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (author.nickname == null) throw ApiException(ErrorCode.NICKNAME_REQUIRED)
        val now = clock.instant()
        val since = now.minus(POST_LIMIT_WINDOW)
        if (postRepository.countByAuthorIdAndCreatedAtAfter(userId, since) >= properties.maxPostsPerHour) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
        val starters = request.starters.map { starter ->
            PostStarter(starter.kind, starter.title.trim(), starter.url)
        }
        val nextStep = request.nextStep?.trim()?.ifEmpty { null }
        val post = Post(
            author = author,
            subjectName = request.subjectName.trim(),
            category = request.category,
            reason = request.reason.trim(),
            nextStep = nextStep,
            starters = starters,
            hooks = request.hooks,
            createdAt = now
        )
        val savedPost = postRepository.save(post)
        return PostDetailResponse.from(savedPost, userId, false)
    }

    @Transactional(readOnly = true)
    fun getPage(category: PostCategory?, hook: PostHook?, cursor: String?, size: Int): PostListResponse {
        val cursorId = parseCursor(cursor)
        // 한 개를 더 읽어 다음 페이지가 있는지 압니다.
        val fetchSize = size + 1
        val posts = postRepository.findPage(category, hook, cursorId, Limit.of(fetchSize))
        val pagePosts = posts.take(size)
        val nextCursor = if (posts.size > size) pagePosts.last().id.toString() else null
        val items = pagePosts.map { post -> PostResponse.from(post) }
        return PostListResponse(items, nextCursor)
    }

    @Transactional(readOnly = true)
    fun getDetail(postId: Long, viewerId: Long?): PostDetailResponse {
        val post = postRepository.findByIdOrNull(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        val isThanked = viewerId != null && thanksRepository.existsById(ThanksId(postId, viewerId))
        return PostDetailResponse.from(post, viewerId, isThanked)
    }

    private fun parseCursor(cursor: String?): Long? {
        if (cursor == null) return null
        val cursorId = cursor.toLongOrNull() ?: throw ApiException(ErrorCode.INVALID_REQUEST)
        if (cursorId <= 0) throw ApiException(ErrorCode.INVALID_REQUEST)
        return cursorId
    }

    companion object {
        private val POST_LIMIT_WINDOW = Duration.ofHours(1)
    }
}
