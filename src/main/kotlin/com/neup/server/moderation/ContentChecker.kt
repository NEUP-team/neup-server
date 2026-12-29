package com.neup.server.moderation

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service

// Google과 AI의 응답을 기다리므로 트랜잭션 안에서 부르지 않습니다. DB 연결이 적어 몇 명만 기다려도 서버 전체가 멈춥니다.
@Service
@EnableConfigurationProperties(ContentCheckProperties::class)
class ContentChecker(
    private val contentCheckStore: ContentCheckStore,
    private val wordChecker: WordChecker,
    private val googleTextChecker: GoogleTextChecker,
    private val bashingChecker: BashingChecker,
    private val properties: ContentCheckProperties
) {

    fun check(userId: Long, target: CheckTarget, texts: List<String>, bashingInput: BashingInput): CheckedContent {
        val content = texts.joinToString("\n")
        val units = unitsOf(content)
        useUserUnits(userId, units)
        val wordOutcome = wordChecker.check(texts)
        rejectIfBlocked(userId, target, wordOutcome, content)

        val canCheckBashing = properties.bashing.enabled && contentCheckStore.tryUseBashingCheck(userId)
        val bashingCheck = if (canCheckBashing) bashingChecker.start(bashingInput) else null
        try {
            val googleOutcome = checkWithGoogle(content, units)
            rejectIfBlocked(userId, target, googleOutcome, content)
            val bashingOutcome = findBashingOutcome(bashingCheck)
            rejectIfBlocked(userId, target, bashingOutcome, content)
            return toChecked(listOf(wordOutcome, googleOutcome, bashingOutcome), content)
        } finally {
            bashingCheck?.cancel()
        }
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

    private fun checkWithGoogle(content: String, units: Int): CheckOutcome {
        if (!properties.google.enabled) return CheckOutcome.PASS
        val outcome = if (contentCheckStore.tryUseGoogleUnits(units)) googleTextChecker.check(content) else null
        return outcome ?: notChecked(GOOGLE_NOT_CHECKED_REASON)
    }

    private fun findBashingOutcome(bashingCheck: BashingChecker.RunningCheck?): CheckOutcome {
        if (!properties.bashing.enabled) return CheckOutcome.PASS
        if (bashingCheck == null) return notChecked(BASHING_LIMIT_REASON)
        return bashingCheck.await() ?: notChecked(BASHING_NOT_CHECKED_REASON)
    }

    private fun notChecked(reason: String): CheckOutcome =
        CheckOutcome(CheckLevel.REVIEW, listOf(reason), isFullyChecked = false)

    private fun toChecked(outcomes: List<CheckOutcome>, content: String): CheckedContent {
        val reasons = outcomes.flatMap { it.reasons }
        if (reasons.isEmpty()) return CheckedContent.CLEAN
        val isFullyChecked = outcomes.all { it.isFullyChecked }
        return CheckedContent(ContentFlag(isFullyChecked = isFullyChecked, reasons = reasons, content = content))
    }

    // Google이 요금을 세는 방식(100자마다 1)과 같게 셉니다.
    private fun unitsOf(content: String): Int =
        Math.ceilDiv(content.codePointCount(0, content.length), CHARACTERS_PER_UNIT).coerceAtLeast(1)

    companion object {
        private const val CHARACTERS_PER_UNIT = 100
        private const val NICKNAME_UNITS = 1
        private const val GOOGLE_NOT_CHECKED_REASON = "Google 검사 못 함"
        private const val BASHING_NOT_CHECKED_REASON = "AI 비난 검사 못 함"
        private const val BASHING_LIMIT_REASON = "AI 비난 검사 한도 넘음"
    }
}
