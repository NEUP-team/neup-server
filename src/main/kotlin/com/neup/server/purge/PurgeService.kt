package com.neup.server.purge

import com.neup.server.user.BlockedNicknameRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
@EnableConfigurationProperties(PurgeProperties::class)
class PurgeService(
    private val purgeRepository: PurgeRepository,
    private val blockedNicknameRepository: BlockedNicknameRepository,
    private val properties: PurgeProperties,
    private val clock: Clock
) {

    @Transactional(readOnly = true, timeout = FIND_TIMEOUT_SECONDS)
    fun findExpiredUserIds(): List<Long> =
        if (properties.enabled) purgeRepository.findExpiredUserIds(withdrawnBefore(), MAX_USERS_PER_RUN) else emptyList()

    @Transactional(readOnly = true, timeout = FIND_TIMEOUT_SECONDS)
    fun findExpiredPostIds(): List<Long> =
        if (properties.enabled) purgeRepository.findExpiredPostIds(deletedBefore(), MAX_POSTS_PER_RUN) else emptyList()

    // 찾은 뒤 다시 로그인했거나 숨김 확인이 시작됐을 수 있으므로, 잠그면서 지워도 되는지 다시 확인합니다.
    // 덕분에 빠진 사람 수와 댓글 수는 탈퇴할 때 이미 뺐으므로 다시 빼지 않습니다.
    @Transactional(timeout = PURGE_TIMEOUT_SECONDS)
    fun purgeUserIfExpired(userId: Long): Boolean {
        if (!properties.enabled) return false
        purgeRepository.lockPurge()
        purgeRepository.lockExpiredUser(userId, withdrawnBefore()) ?: return false
        // 아래에서 숨긴 댓글의 기록을 지우면 위반이 취소되어 제재가 풀리므로, 그보다 먼저 막습니다.
        blockedNicknameRepository.blockNicknameIfSanctioned(userId, clock.instant())
        purgeRepository.lockCommentsRelatedToUser(userId)
        purgeRepository.lockPostsByAuthorId(userId)
        purgeRepository.anonymizeReportsByReporterId(userId)
        purgeRepository.deleteCommentReportsByTargetUserId(userId)
        purgeRepository.deleteHiddenCommentsByAuthorId(userId)
        return purgeRepository.deleteUser(userId) > 0
    }

    @Transactional(timeout = PURGE_TIMEOUT_SECONDS)
    fun purgePostIfExpired(postId: Long): Boolean {
        if (!properties.enabled) return false
        purgeRepository.lockPurge()
        purgeRepository.lockCommentsByPostId(postId)
        return purgeRepository.deleteExpiredPost(postId, deletedBefore()) > 0
    }

    private fun withdrawnBefore() = clock.instant().minus(properties.withdrawnUserRetention)

    private fun deletedBefore() = clock.instant().minus(properties.deletedPostRetention)

    companion object {
        private const val FIND_TIMEOUT_SECONDS = 5
        private const val PURGE_TIMEOUT_SECONDS = 10
        private const val MAX_USERS_PER_RUN = 100
        private const val MAX_POSTS_PER_RUN = 1000
    }
}
