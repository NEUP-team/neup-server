package com.neup.server.common.ratelimit

import org.springframework.data.domain.Limit
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class RequestBlockService(
    private val requestBlockRepository: RequestBlockRepository,
    private val properties: RequestBlockProperties,
    private val clock: Clock
) {

    @Transactional(readOnly = true, timeout = QUERY_TIMEOUT_SECONDS)
    fun getActiveBlocks(): List<RequestBlock> =
        requestBlockRepository.findActive(clock.instant(), Limit.of(properties.maxLoadedBlocks))

    @Transactional(timeout = QUERY_TIMEOUT_SECONDS)
    fun block(target: BlockTarget): Boolean {
        val now = clock.instant()
        val expiresAt = now.plus(properties.blockDuration)
        return requestBlockRepository.insertOrRenewExpired(target.type.name, target.value, now, expiresAt) > 0
    }

    // IP는 개인정보라 끝난 차단을 계속 남겨 두지 않습니다.
    @Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
    @Transactional
    fun deleteExpiredBlocks() {
        requestBlockRepository.deleteExpired(clock.instant().minus(properties.expiredRetention))
    }

    companion object {
        private const val QUERY_TIMEOUT_SECONDS = 3
    }
}
