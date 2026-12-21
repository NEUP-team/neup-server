package com.neup.server.post

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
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
        return PostDetailResponse.from(savedPost, userId)
    }

    @Transactional(readOnly = true)
    fun getDetail(postId: Long, viewerId: Long?): PostDetailResponse {
        val post = postRepository.findByIdOrNull(postId) ?: throw ApiException(ErrorCode.POST_NOT_FOUND)
        return PostDetailResponse.from(post, viewerId)
    }

    companion object {
        private val POST_LIMIT_WINDOW = Duration.ofHours(1)
    }
}
