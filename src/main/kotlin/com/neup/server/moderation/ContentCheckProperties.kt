package com.neup.server.moderation

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("neup.content-check")
data class ContentCheckProperties(
    val maxUnitsPerUserPerDay: Int,
    val wordRefreshInterval: Duration,
    val blockedContentRetention: Duration,
    val google: Google
) {
    init {
        require(maxUnitsPerUserPerDay >= MIN_DAILY_UNITS) { "한 사람의 하루 검사 한도가 가장 긴 글보다 작습니다." }
        require(google.maxUnitsPerDay >= MIN_DAILY_UNITS) { "Google 검사의 하루 한도가 가장 긴 글보다 작습니다." }
    }

    data class Google(
        val enabled: Boolean,
        val url: String,
        val tokenUrl: String,
        val maxUnitsPerDay: Int,
        val connectTimeout: Duration,
        val readTimeout: Duration
    )

    companion object {
        private const val MIN_DAILY_UNITS = 5
    }
}
