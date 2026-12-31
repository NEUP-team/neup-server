package com.neup.server.moderation

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("neup.content-check")
data class ContentCheckProperties(
    val maxUnitsPerUserPerDay: Int,
    val wordRefreshInterval: Duration,
    val blockedContentRetention: Duration,
    val repeatedBlock: RepeatedBlock,
    val google: Google,
    val ai: Ai,
    val link: Link
) {
    init {
        require(maxUnitsPerUserPerDay >= MIN_DAILY_UNITS) { "한 사람의 하루 검사 한도가 가장 긴 글보다 작습니다." }
        require(repeatedBlock.suspendThreshold > 1) { "한 번 막혔다고 바로 쓰기를 정지할 수 없습니다." }
        require(repeatedBlock.reviewThreshold > 0) { "확인 목록에 넣을 횟수가 0보다 커야 합니다." }
        require(repeatedBlock.countWindow <= blockedContentRetention) { "막은 내용을 지운 뒤까지 셀 수 없습니다." }
        require(google.maxUnitsPerDay >= MIN_DAILY_UNITS) { "Google 검사의 하루 한도가 가장 긴 글보다 작습니다." }
        require(!ai.enabled || (ai.organizationId.isNotBlank() && ai.federationRuleId.isNotBlank())) {
            "AI 검사를 켜려면 Anthropic 조직 ID와 연결 규칙 ID가 필요합니다."
        }
        require(ai.maxChecksPerDay >= 0) { "AI 검사의 하루 한도가 0보다 작습니다." }
        require(link.maxLinksPerDay in 0..MAX_FREE_DAILY_LINKS) { "링크 검사의 하루 한도가 무료 범위를 벗어납니다." }
        require(link.maxLinksPerUserPerDay >= ContentChecker.MAX_LINKS) { "한 사람의 하루 링크 한도가 한 번에 검사하는 링크 수보다 작습니다." }
    }

    data class RepeatedBlock(
        val suspendThreshold: Int,
        val countWindow: Duration,
        val writeSuspension: Duration,
        val reviewThreshold: Int
    )

    data class Google(
        val enabled: Boolean,
        val url: String,
        val tokenUrl: String,
        val maxUnitsPerDay: Int,
        val connectTimeout: Duration,
        val readTimeout: Duration
    )

    data class Ai(
        val enabled: Boolean,
        // false면 나쁜 글도 막지 않고 확인 목록에만 넣습니다.
        val blockEnabled: Boolean,
        val url: String,
        val model: String,
        val identityTokenUrl: String,
        val tokenUrl: String,
        val organizationId: String,
        val federationRuleId: String,
        val maxChecksPerDay: Int,
        val maxChecksPerUserPerDay: Int,
        val timeout: Duration
    )

    data class Link(
        val enabled: Boolean,
        val url: String,
        val maxLinksPerDay: Int,
        val maxLinksPerUserPerDay: Int,
        val timeout: Duration
    )

    companion object {
        private const val MIN_DAILY_UNITS = 5

        // 결제 계정마다 한 달에 10만 건까지 무료라, 31일 내내 채워도 넘지 않는 값입니다.
        private const val MAX_FREE_DAILY_LINKS = 3_000
    }
}
