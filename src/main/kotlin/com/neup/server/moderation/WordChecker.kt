package com.neup.server.moderation

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class WordChecker(private val wordRuleStore: WordRuleStore) {

    fun check(texts: List<String>): CheckOutcome {
        val rules = wordRuleStore.findRules()
        // 목록을 넣지 않은 채 켜진 서버를 운영자가 알아채도록, 검사하지 못한 것으로 확인 목록에 넣습니다.
        if (rules.isEmpty()) return CheckOutcome(CheckLevel.REVIEW, listOf(NOT_CHECKED_REASON), isFullyChecked = false)
        val variants = texts.flatMap { text -> WordVariants.of(text) }
        val matched = rules.filter { rule -> variants.any { matches(rule, it) } }
        val blocked = matched.filter { it.action == BannedWordAction.BLOCK }
        if (blocked.isNotEmpty()) return CheckOutcome(CheckLevel.BLOCK, reasonsOf(blocked))
        if (matched.isNotEmpty()) return CheckOutcome(CheckLevel.REVIEW, reasonsOf(matched))
        return CheckOutcome.PASS
    }

    private fun matches(rule: WordRule, text: String): Boolean =
        try {
            rule.matches(text)
        } catch (_: WordRule.RuleTooSlowException) {
            log.error("너무 오래 걸리는 금칙어를 건너뜀. id={}", rule.id)
            false
        }

    private fun reasonsOf(rules: List<WordRule>): List<String> = rules.map { "금칙어 ${it.category}" }.distinct()

    companion object {
        private val log = LoggerFactory.getLogger(WordChecker::class.java)
        private const val NOT_CHECKED_REASON = "금칙어 검사 못 함"
    }
}
