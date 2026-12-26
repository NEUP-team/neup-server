package com.neup.server.purge

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("neup.purge")
data class PurgeProperties(
    val enabled: Boolean,
    val withdrawnUserRetention: Duration,
    val deletedPostRetention: Duration
) {
    init {
        // 되돌릴 수 없으므로, 기간을 잘못 적어 방금 지운 것까지 지우는 일이 없게 서버를 켤 때 막습니다.
        require(withdrawnUserRetention >= MIN_RETENTION) { "탈퇴한 계정의 보관 기간이 너무 짧습니다." }
        require(deletedPostRetention >= MIN_RETENTION) { "지운 글의 보관 기간이 너무 짧습니다." }
    }

    companion object {
        private val MIN_RETENTION: Duration = Duration.ofDays(7)
    }
}
