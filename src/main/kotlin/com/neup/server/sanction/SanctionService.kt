package com.neup.server.sanction

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.user.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class SanctionService(
    private val userSanctionRepository: UserSanctionRepository,
    private val userViolationRepository: UserViolationRepository,
    private val userRepository: UserRepository,
    private val clock: Clock
) {

    @Transactional(readOnly = true)
    fun isBanned(userId: Long): Boolean = userSanctionRepository.existsByUserIdAndBannedAtIsNotNull(userId)

    @Transactional(readOnly = true)
    fun checkNotBanned(userId: Long) {
        val sanction = userSanctionRepository.findByUserId(userId) ?: return
        if (sanction.bannedAt != null) throw AccountSuspendedException(sanction.violatedRule)
    }

    @Transactional(readOnly = true)
    fun checkCanWrite(userId: Long) {
        if (findWriteSuspension(userId) != null) throw ApiException(ErrorCode.WRITE_SUSPENDED)
    }

    @Transactional(readOnly = true)
    fun getMine(userId: Long): SanctionResponse {
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        val suspension = findWriteSuspension(userId)
        return SanctionResponse(suspension?.writeSuspendedUntil, suspension?.violatedRule)
    }

    // 취소한 위반과, 규칙을 고르는 칸이 생기기 전에 내린 것은 빠집니다.
    @Transactional(readOnly = true)
    fun findViolatedRules(userId: Long, targets: Collection<ViolationTarget>): Map<ViolationTarget, ViolatedRule> {
        if (targets.isEmpty()) return emptyMap()
        val postIds = targets.map { it.postId }.toSet()
        val commentIds = targets.mapNotNull { it.commentId }.toSet()
        return userViolationRepository.findActive(userId, postIds, commentIds)
            .mapNotNull { violation ->
                val rule = violation.violatedRule ?: return@mapNotNull null
                ViolationTarget(violation.postId, violation.commentId) to rule
            }
            .toMap()
    }

    private fun findWriteSuspension(userId: Long): UserSanction? {
        val sanction = userSanctionRepository.findByUserId(userId) ?: return null
        if (sanction.bannedAt != null) throw AccountSuspendedException(sanction.violatedRule)
        val suspendedUntil = sanction.writeSuspendedUntil ?: return null
        return if (suspendedUntil.isAfter(clock.instant())) sanction else null
    }
}
