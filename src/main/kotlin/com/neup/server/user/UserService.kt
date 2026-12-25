package com.neup.server.user

import com.neup.server.bookmark.BookmarkRepository
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostHook
import com.neup.server.post.PostHookCount
import com.neup.server.post.PostRepository
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class UserService(
    private val userRepository: UserRepository,
    private val postRepository: PostRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val withdrawalService: WithdrawalService,
    private val randomNicknameGenerator: RandomNicknameGenerator,
    private val clock: Clock
) {

    @Transactional
    fun findOrCreate(provider: AuthProvider, providerUserId: String): Long {
        val existing = userRepository.findByProviderAndProviderUserId(provider, providerUserId)
            ?: return create(provider, providerUserId)
        // 탈퇴한 사람이 다시 로그인하면 되돌립니다. 완전히 지우기 전까지는 같은 계정으로 새로 가입할 수 없습니다.
        if (existing.withdrawnAt != null) withdrawalService.restore(existing.id)
        return existing.id
    }

    @Transactional(readOnly = true)
    fun getMe(userId: Long): UserResponse = UserResponse.from(findUser(userId))

    @Transactional(readOnly = true)
    fun getStats(userId: Long): UserStatsResponse {
        val user = findUser(userId)
        val stats = postRepository.findStatsWithHiddenByAuthorId(user.id)
        val bookmarkCount = bookmarkRepository.countByUserId(user.id)
        return UserStatsResponse.from(stats, bookmarkCount, findTopHooks(user.id))
    }

    // 보이는 소개 글이 있는 사람만 보여 줘, 글을 쓰지 않은 사람의 닉네임과 가입 여부를 번호로 훑어 알아내지 못하게 합니다.
    @Transactional(readOnly = true)
    fun getProfile(userId: Long): UserProfileResponse {
        val user = userRepository.findByIdAndWithdrawnAtIsNull(userId)
            ?: throw ApiException(ErrorCode.USER_NOT_FOUND)
        val nickname = user.nickname ?: throw ApiException(ErrorCode.USER_NOT_FOUND)
        if (!postRepository.existsVisibleByAuthorId(user.id)) {
            throw ApiException(ErrorCode.USER_NOT_FOUND)
        }
        return UserProfileResponse(user.id, nickname, findTopHooks(user.id))
    }

    @Transactional
    fun changeNickname(userId: Long, nickname: String): UserResponse {
        val user = findUser(userId)
        if (userRepository.existsNicknameOfOtherUser(nickname, userId)) {
            throw ApiException(ErrorCode.NICKNAME_DUPLICATED)
        }
        user.changeNickname(nickname)
        try {
            userRepository.flush()
        } catch (_: DataIntegrityViolationException) {
            // 확인과 저장 사이에 다른 사람이 같은 닉네임을 먼저 가져간 경우입니다.
            throw ApiException(ErrorCode.NICKNAME_DUPLICATED)
        }
        return UserResponse.from(user)
    }

    private fun create(provider: AuthProvider, providerUserId: String): Long {
        repeat(MAX_NICKNAME_ATTEMPTS) {
            userRepository.insertWithTemporaryNickname(
                provider = provider.name,
                providerUserId = providerUserId,
                nickname = randomNicknameGenerator.generate(),
                createdAt = clock.instant()
            )
            // 저장하지 못했어도 같은 계정이 동시에 가입했으면 그 사용자를 찾고, 닉네임만 겹쳤으면 다시 만듭니다.
            val user = userRepository.findByProviderAndProviderUserId(provider, providerUserId)
            if (user != null) return user.id
        }
        throw IllegalStateException("겹치지 않는 임의 닉네임을 만들지 못했습니다.")
    }

    private fun findTopHooks(userId: Long): List<PostHook> =
        postRepository.findHookCountsByAuthorId(userId)
            .sortedWith(TOP_HOOK_ORDER)
            .take(MAX_TOP_HOOKS)
            .map { it.hook }

    // 토큰은 맞지만 사용자가 없으면(지워지거나 탈퇴한 계정) 로그인부터 다시 하게 합니다.
    private fun findUser(userId: Long): User =
        userRepository.findByIdAndWithdrawnAtIsNull(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)

    companion object {
        private const val MAX_NICKNAME_ATTEMPTS = 10
        private const val MAX_TOP_HOOKS = 3
        private val TOP_HOOK_ORDER = compareByDescending<PostHookCount> { it.postCount }
            .thenByDescending { it.latestPostId }
            .thenBy { it.hook }
    }
}
