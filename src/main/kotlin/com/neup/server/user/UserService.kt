package com.neup.server.user

import com.neup.server.bookmark.BookmarkRepository
import com.neup.server.comment.CommentRepository
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostHook
import com.neup.server.post.PostHookCount
import com.neup.server.post.PostRepository
import com.neup.server.purge.PurgeService
import com.neup.server.sanction.SanctionService
import com.neup.server.thanks.ThanksRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
@EnableConfigurationProperties(NicknameProperties::class)
class UserService(
    private val userRepository: UserRepository,
    private val blockedNicknameRepository: BlockedNicknameRepository,
    private val impersonationChecker: ImpersonationChecker,
    private val postRepository: PostRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val thanksRepository: ThanksRepository,
    private val commentRepository: CommentRepository,
    private val withdrawalService: WithdrawalService,
    private val purgeService: PurgeService,
    private val sanctionService: SanctionService,
    private val randomNicknameGenerator: RandomNicknameGenerator,
    private val nicknameProperties: NicknameProperties,
    private val clock: Clock
) {

    // 가입하지 않은 사람이면 null입니다. 약관에 동의하기 전에는 회원을 만들지 않습니다.
    @Transactional(timeout = LOGIN_TIMEOUT_SECONDS)
    fun findForLogin(account: SocialAccount): LoginUser? {
        val existing = userRepository.findByProviderAndProviderUserId(account.provider, account.providerUserId)
            ?: return null
        // 탈퇴한 계정도 되돌리기 전에 확인해, 탈퇴했다가 다시 로그인해 이용 정지를 피하지 못하게 합니다.
        sanctionService.checkNotBanned(existing.id)
        if (existing.withdrawnAt == null) return LoginUser(existing.id, isRestored = false)
        // 정리 작업이 아직 돌지 않았어도 기한이 지난 계정은 되돌리지 않고, 지운 뒤 처음 온 사람처럼 가입하게 합니다.
        if (purgeService.purgeUserIfExpired(existing.id)) return null
        withdrawalService.restore(existing.id)
        // 되돌리려고 기다리는 동안 정리 작업이 먼저 지웠으면 다시 가입하게 합니다.
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(existing.id)) return null
        return LoginUser(existing.id, isRestored = true)
    }

    // 이미 가입한 계정이면 null입니다. 동시에 가입해도 한 번만 만들어지고 나머지는 null을 받습니다.
    @Transactional(timeout = LOGIN_TIMEOUT_SECONDS)
    fun create(account: SocialAccount): Long? {
        repeat(MAX_NICKNAME_ATTEMPTS) {
            val insertedCount = userRepository.insertWithTemporaryNickname(
                provider = account.provider.name,
                providerUserId = account.providerUserId,
                nickname = randomNicknameGenerator.generate(),
                createdAt = clock.instant()
            )
            val user = userRepository.findByProviderAndProviderUserId(account.provider, account.providerUserId)
            // 저장하지 못했는데 그 계정이 없으면 닉네임만 겹친 것이라 다시 만듭니다.
            if (user != null) return if (insertedCount > 0) user.id else null
        }
        throw IllegalStateException("겹치지 않는 임의 닉네임을 만들지 못했습니다.")
    }

    @Transactional(readOnly = true)
    fun getMe(userId: Long): UserResponse = createResponse(findUser(userId))

    @Transactional(readOnly = true)
    fun getStats(userId: Long): UserStatsResponse {
        val user = findUser(userId)
        val stats = postRepository.findStatsWithHiddenByAuthorId(user.id)
        val bookmarkCount = bookmarkRepository.countByUserId(user.id)
        val thankedPostCount = thanksRepository.countByUserId(user.id)
        val commentCount = commentRepository.countWithHiddenByAuthorId(user.id)
        return UserStatsResponse.from(
            stats = stats,
            bookmarkCount = bookmarkCount,
            thankedPostCount = thankedPostCount,
            commentCount = commentCount,
            topHooks = findTopHooks(user.id)
        )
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
        // 여러 탭에서 동시에 바꿔도 한 번만 바뀌게 잠급니다.
        val user = userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (!user.hasTemporaryNickname && user.nickname == nickname) return createResponse(user)
        if (findNicknameChangeableAt(user) != null) throw ApiException(ErrorCode.NICKNAME_CHANGE_LIMITED)
        if (impersonationChecker.isImpersonating(nickname)) throw ApiException(ErrorCode.CONTENT_NOT_ALLOWED)
        val isOnlyCaseChanged = nickname.equals(user.nickname, ignoreCase = true)
        // 제재받은 사람이 막 놓은 닉네임을 가져가지 못하게, 쓰는 사람이 있는지 먼저 보고 막은 닉네임인지 나중에 봅니다.
        // 제재받은 닉네임인지 드러나지 않게, 둘 다 똑같이 응답합니다.
        if (userRepository.existsNicknameOfOtherUser(nickname, userId) ||
            (!isOnlyCaseChanged && blockedNicknameRepository.isBlocked(nickname))
        ) {
            throw ApiException(ErrorCode.NICKNAME_DUPLICATED)
        }
        val now = clock.instant()
        // 대소문자만 바꾸면 여전히 본인이 쓰는 닉네임이라 막지 않습니다.
        if (!isOnlyCaseChanged) blockedNicknameRepository.blockNicknameIfSanctioned(userId, now)
        user.changeNickname(nickname, now)
        try {
            userRepository.flush()
        } catch (_: DataIntegrityViolationException) {
            // 확인과 저장 사이에 다른 사람이 같은 닉네임을 먼저 가져간 경우입니다.
            throw ApiException(ErrorCode.NICKNAME_DUPLICATED)
        }
        return createResponse(user)
    }

    private fun createResponse(user: User): UserResponse = UserResponse.from(user, findNicknameChangeableAt(user))

    private fun findNicknameChangeableAt(user: User): Instant? =
        user.nicknameChangedAt?.plus(nicknameProperties.changeInterval)?.takeIf { it.isAfter(clock.instant()) }

    private fun findTopHooks(userId: Long): List<PostHook> =
        postRepository.findHookCountsByAuthorId(userId)
            .sortedWith(TOP_HOOK_ORDER)
            .take(MAX_TOP_HOOKS)
            .map { it.hook }

    // 토큰은 맞지만 사용자가 없으면(지워지거나 탈퇴한 계정) 로그인부터 다시 하게 합니다.
    private fun findUser(userId: Long): User =
        userRepository.findByIdAndWithdrawnAtIsNull(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)

    companion object {
        private const val LOGIN_TIMEOUT_SECONDS = 10
        private const val MAX_NICKNAME_ATTEMPTS = 10
        private const val MAX_TOP_HOOKS = 3
        private val TOP_HOOK_ORDER = compareByDescending<PostHookCount> { it.postCount }
            .thenByDescending { it.latestPostId }
            .thenBy { it.hook }
    }
}
