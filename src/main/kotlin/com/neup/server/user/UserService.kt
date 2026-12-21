package com.neup.server.user

import com.neup.server.bookmark.BookmarkRepository
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostRepository
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class UserService(
    private val userRepository: UserRepository,
    private val postRepository: PostRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val clock: Clock
) {

    @Transactional
    fun findOrCreate(provider: AuthProvider, providerUserId: String): Long {
        val existing = userRepository.findByProviderAndProviderUserId(provider, providerUserId)
        if (existing != null) return existing.id
        val created = userRepository.save(User(provider, providerUserId, clock.instant()))
        return created.id
    }

    @Transactional(readOnly = true)
    fun getMe(userId: Long): UserResponse = UserResponse.from(findUser(userId))

    @Transactional(readOnly = true)
    fun getStats(userId: Long): UserStatsResponse {
        val user = findUser(userId)
        val stats = postRepository.findStatsByAuthorId(user.id)
        val bookmarkCount = bookmarkRepository.countByUserId(user.id)
        return UserStatsResponse.from(stats, bookmarkCount)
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

    // 토큰은 맞지만 사용자가 없으면(지워진 계정) 로그인부터 다시 하게 합니다.
    private fun findUser(userId: Long): User =
        userRepository.findByIdOrNull(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
}
