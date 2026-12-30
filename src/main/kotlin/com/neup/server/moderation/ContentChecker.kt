package com.neup.server.moderation

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service

// Google과 AI, 링크 검사의 응답을 기다리므로 트랜잭션 안에서 부르지 않습니다. DB 연결이 적어 몇 명만 기다려도 서버 전체가 멈춥니다.
@Service
@EnableConfigurationProperties(ContentCheckProperties::class)
class ContentChecker(
    private val contentCheckStore: ContentCheckStore,
    private val wordChecker: WordChecker,
    private val googleTextChecker: GoogleTextChecker,
    private val aiTextChecker: AiTextChecker,
    private val linkChecker: LinkChecker,
    private val properties: ContentCheckProperties
) {

    fun check(
        userId: Long,
        target: CheckTarget,
        texts: List<String>,
        aiCheckInput: AiCheckInput,
        guideLinks: List<String> = emptyList()
    ): CheckedContent {
        val content = texts.joinToString("\n")
        val units = unitsOf(content)
        val links = (guideLinks + TextLinks.find(texts)).distinct()
        useUserUnits(userId, units)
        useUserLinks(userId, links)
        val wordOutcome = wordChecker.check(texts)
        rejectIfBlocked(userId, target, wordOutcome, content)

        val canCheckWithAi = properties.ai.enabled && contentCheckStore.tryUseAiCheck(userId)
        val linkChecks = startLinkChecks(links)
        val aiCheck = if (canCheckWithAi) aiTextChecker.start(aiCheckInput) else null
        try {
            val googleOutcome = checkWithGoogle(content, units)
            rejectIfBlocked(userId, target, googleOutcome, content)
            val aiOutcome = findAiOutcome(aiCheck)
            rejectIfBlocked(userId, target, aiOutcome, content)
            val linkOutcome = findLinkOutcome(links, linkChecks)
            val contentWithLinks = contentWithLinksOf(texts, guideLinks)
            rejectIfBlocked(userId, target, linkOutcome, contentWithLinks)
            val outcomes = listOf(wordOutcome, googleOutcome, aiOutcome, linkOutcome)
            return toChecked(outcomes, if (linkOutcome == CheckOutcome.PASS) content else contentWithLinks)
        } finally {
            aiCheck?.cancel()
            linkChecks.forEach { it.cancel() }
        }
    }

    // 글자는 그대로 두고 입문 자료의 주소만 바꿨을 때 씁니다. 글자는 확인 목록에 함께 적으려고 받습니다.
    fun checkGuideLinks(
        userId: Long,
        target: CheckTarget,
        texts: List<String>,
        guideLinks: List<String>
    ): CheckedContent {
        useUserLinks(userId, guideLinks)
        val linkChecks = startLinkChecks(guideLinks)
        try {
            val outcome = findLinkOutcome(guideLinks, linkChecks)
            val content = contentWithLinksOf(texts, guideLinks)
            rejectIfBlocked(userId, target, outcome, content)
            return toChecked(listOf(outcome), content)
        } finally {
            linkChecks.forEach { it.cancel() }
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

    // 검사 없이 올리지 않고 막습니다. 한 사람이 링크만 계속 바꿔 서버 전체의 한도를 다 쓰지 못하게 합니다.
    private fun useUserLinks(userId: Long, links: List<String>) {
        if (!shouldCheck(links)) return
        if (!contentCheckStore.tryUseUserLinks(userId, countToCheck(links))) {
            throw ApiException(ErrorCode.DAILY_LIMIT_EXCEEDED)
        }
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

    private fun findAiOutcome(aiCheck: RunningCheck?): CheckOutcome {
        if (!properties.ai.enabled) return CheckOutcome.PASS
        if (aiCheck == null) return notChecked(AI_LIMIT_REASON)
        return aiCheck.await() ?: notChecked(AI_NOT_CHECKED_REASON)
    }

    private fun shouldCheck(links: List<String>): Boolean = properties.link.enabled && links.isNotEmpty()

    private fun startLinkChecks(links: List<String>): List<RunningCheck> {
        val canCheck = shouldCheck(links) && contentCheckStore.tryUseLinks(countToCheck(links))
        return if (canCheck) linkChecker.start(links.take(MAX_LINKS)) else emptyList()
    }

    private fun findLinkOutcome(links: List<String>, linkChecks: List<RunningCheck>): CheckOutcome {
        if (!shouldCheck(links)) return CheckOutcome.PASS
        if (linkChecks.isEmpty()) return notChecked(LINK_LIMIT_REASON)
        val outcomes = linkChecks.map { it.await() }
        // 하나라도 위험하면, 다른 링크를 검사하지 못했어도 막습니다.
        val blockedReasons = outcomes.filterNotNull().flatMap { it.reasons }.distinct()
        if (blockedReasons.isNotEmpty()) return CheckOutcome(CheckLevel.BLOCK, blockedReasons)
        if (null in outcomes) return notChecked(LINK_NOT_CHECKED_REASON)
        return if (links.size > MAX_LINKS) notChecked(TOO_MANY_LINKS_REASON) else CheckOutcome.PASS
    }

    private fun countToCheck(links: List<String>): Int = links.size.coerceAtMost(MAX_LINKS)

    private fun contentWithLinksOf(texts: List<String>, guideLinks: List<String>): String =
        (texts + guideLinks).joinToString("\n")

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
        // 짧은 주소를 잔뜩 적어 한도를 빨리 쓰지 못하게 합니다. 넘는 주소는 확인 목록에서 봅니다.
        const val MAX_LINKS = 8
        private const val CHARACTERS_PER_UNIT = 100
        private const val NICKNAME_UNITS = 1
        private const val GOOGLE_NOT_CHECKED_REASON = "Google 검사 못 함"
        private const val AI_NOT_CHECKED_REASON = "AI 검사 못 함"
        private const val AI_LIMIT_REASON = "AI 검사 한도 넘음"
        private const val LINK_NOT_CHECKED_REASON = "링크 검사 못 함"
        private const val TOO_MANY_LINKS_REASON = "링크가 많아 모두 검사하지 못함"
        private const val LINK_LIMIT_REASON = "링크 검사 한도 넘음"
    }
}
