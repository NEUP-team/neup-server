package com.neup.server.moderation

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service

// Google 응답을 기다리므로 트랜잭션 안에서 부르지 않습니다. DB 연결이 적어 몇 명만 기다려도 서버 전체가 멈춥니다.
@Service
@EnableConfigurationProperties(ContentCheckProperties::class)
class ContentChecker(
    private val contentCheckStore: ContentCheckStore,
    private val wordChecker: WordChecker,
    private val googleTextChecker: GoogleTextChecker,
    private val properties: ContentCheckProperties
) {

    fun check(userId: Long, target: CheckTarget, texts: List<String>): CheckedContent {
        val content = texts.joinToString("\n")
        val units = unitsOf(content)
        useUserUnits(userId, units)
        val wordOutcome = wordChecker.check(texts)
        rejectIfBlocked(userId, target, wordOutcome, content)
        if (!properties.google.enabled) return toChecked(wordOutcome.reasons, wordOutcome.isFullyChecked, content)

        val googleOutcome = if (contentCheckStore.tryUseGoogleUnits(units)) googleTextChecker.check(content) else null
        if (googleOutcome == null) {
            val reasons = wordOutcome.reasons + NOT_CHECKED_REASON
            return toChecked(reasons, false, content)
        }
        rejectIfBlocked(userId, target, googleOutcome, content)
        return toChecked(wordOutcome.reasons + googleOutcome.reasons, wordOutcome.isFullyChecked, content)
    }

    // 닉네임은 짧아 점수가 믿기 어렵고 글처럼 숨길 수도 없으므로, 뜻이 분명한 금칙어만 막습니다.
    fun checkNickname(userId: Long, nickname: String) {
        useUserUnits(userId, NICKNAME_UNITS)
        rejectIfBlocked(userId, CheckTarget.NICKNAME, wordChecker.check(listOf(nickname)), nickname)
    }

    // 막힌 것까지 세어, 어느 말이 막히는지 끝없이 시험하거나 막은 기록을 쌓지 못하게 합니다.
    private fun useUserUnits(userId: Long, units: Int) {
        if (!contentCheckStore.tryUseUserUnits(userId, units)) throw ApiException(ErrorCode.DAILY_LIMIT_EXCEEDED)
    }

    private fun rejectIfBlocked(userId: Long, target: CheckTarget, outcome: CheckOutcome, content: String) {
        if (outcome.level != CheckLevel.BLOCK) return
        contentCheckStore.saveBlocked(userId, target, outcome.reasons, content)
        throw ApiException(ErrorCode.CONTENT_NOT_ALLOWED)
    }

    private fun toChecked(reasons: List<String>, isFullyChecked: Boolean, content: String): CheckedContent =
        if (reasons.isEmpty()) {
            CheckedContent.CLEAN
        } else {
            CheckedContent(ContentFlag(isFullyChecked = isFullyChecked, reasons = reasons, content = content))
        }

    // Google이 요금을 세는 방식(100자마다 1)과 같게 셉니다.
    private fun unitsOf(content: String): Int =
        Math.ceilDiv(content.codePointCount(0, content.length), CHARACTERS_PER_UNIT).coerceAtLeast(1)

    companion object {
        private const val CHARACTERS_PER_UNIT = 100
        private const val NICKNAME_UNITS = 1
        private const val NOT_CHECKED_REASON = "Google 검사 못 함"
    }
}
