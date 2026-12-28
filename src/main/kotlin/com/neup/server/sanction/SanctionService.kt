package com.neup.server.sanction

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.user.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
class SanctionService(
    private val userSanctionRepository: UserSanctionRepository,
    private val userRepository: UserRepository,
    private val clock: Clock
) {

    @Transactional(readOnly = true)
    fun isBanned(userId: Long): Boolean = userSanctionRepository.existsByUserIdAndBannedAtIsNotNull(userId)

    @Transactional(readOnly = true)
    fun checkCanWrite(userId: Long) {
        if (findWriteSuspendedUntil(userId) != null) throw ApiException(ErrorCode.WRITE_SUSPENDED)
    }

    @Transactional(readOnly = true)
    fun getMine(userId: Long): SanctionResponse {
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        return SanctionResponse(findWriteSuspendedUntil(userId))
    }

    private fun findWriteSuspendedUntil(userId: Long): Instant? {
        val sanction = userSanctionRepository.findByUserId(userId) ?: return null
        if (sanction.bannedAt != null) throw ApiException(ErrorCode.ACCOUNT_SUSPENDED)
        return sanction.writeSuspendedUntil?.takeIf { it.isAfter(clock.instant()) }
    }
}
