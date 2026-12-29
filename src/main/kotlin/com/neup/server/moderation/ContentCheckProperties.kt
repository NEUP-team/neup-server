package com.neup.server.moderation

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("neup.content-check")
data class ContentCheckProperties(
    val maxUnitsPerUserPerDay: Int,
    val wordRefreshInterval: Duration,
    val blockedContentRetention: Duration,
    val google: Google,
    val bashing: Bashing
) {
    init {
        require(maxUnitsPerUserPerDay >= MIN_DAILY_UNITS) { "한 사람의 하루 검사 한도가 가장 긴 글보다 작습니다." }
        require(google.maxUnitsPerDay >= MIN_DAILY_UNITS) { "Google 검사의 하루 한도가 가장 긴 글보다 작습니다." }
        require(!bashing.enabled || bashing.projectId.isNotBlank()) { "AI 비난 검사를 켜려면 프로젝트 ID가 필요합니다." }
        require(bashing.maxChecksPerDay >= 0) { "AI 비난 검사의 하루 한도가 0보다 작습니다." }
    }

    data class Google(
        val enabled: Boolean,
        val url: String,
        val tokenUrl: String,
        val maxUnitsPerDay: Int,
        val connectTimeout: Duration,
        val readTimeout: Duration
    )

    data class Bashing(
        val enabled: Boolean,
        // false면 깎아내리는 말도 막지 않고 확인 목록에만 넣습니다.
        val blockEnabled: Boolean,
        val url: String,
        val projectId: String,
        val maxChecksPerDay: Int,
        val maxChecksPerUserPerDay: Int,
        val timeout: Duration
    )

    companion object {
        private const val MIN_DAILY_UNITS = 5
    }
}
