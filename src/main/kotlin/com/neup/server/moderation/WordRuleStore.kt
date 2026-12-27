package com.neup.server.moderation

import org.slf4j.LoggerFactory
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.concurrent.locks.ReentrantLock

// 글마다 DB를 읽지 않게 목록을 기억해 두고, 운영자가 표를 고치면 배포 없이 적용되게 정해 둔 간격으로 다시 읽습니다.
@Component
class WordRuleStore(
    private val bannedWordRepository: BannedWordRepository,
    private val properties: ContentCheckProperties,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock
) {

    private val lock = ReentrantLock()

    @Volatile
    private var loaded: LoadedRules? = null

    fun findRules(): List<WordRule> {
        val current = loaded
        val now = clock.instant()
        if (current != null && now.isBefore(current.refreshAt)) return current.rules
        // 이미 다른 요청이 다시 읽는 중이면 기다리지 않고 지금 목록을 씁니다. 처음 읽을 때만 기다립니다.
        if (current == null) lock.lock() else if (!lock.tryLock()) return current.rules
        try {
            return refresh(now)
        } finally {
            lock.unlock()
        }
    }

    private fun refresh(now: Instant): List<WordRule> {
        val previous = loaded
        if (previous != null && now.isBefore(previous.refreshAt)) return previous.rules
        val rules = try {
            load()
        } catch (e: RuntimeException) {
            // 한 번도 읽지 못했으면 검사 없이 올리지 않도록 요청을 실패시킵니다.
            if (previous == null) throw e
            log.error("금칙어를 다시 읽지 못해 전에 읽은 목록을 씀", e)
            previous.rules
        }
        loaded = LoadedRules(rules, now.plus(properties.wordRefreshInterval))
        return rules
    }

    private fun load(): List<WordRule> {
        val words = transactionTemplate.execute { bannedWordRepository.findEnabled(Limit.of(MAX_WORDS + 1)) }.orEmpty()
        if (words.size > MAX_WORDS) log.error("금칙어가 {}개를 넘어 나머지는 쓰지 않음", MAX_WORDS)
        val rules = words.take(MAX_WORDS).mapNotNull { word -> toRule(word) }
        if (rules.isEmpty()) log.error("쓸 수 있는 금칙어가 없어 금칙어 검사를 하지 못함")
        return rules
    }

    // 표를 잘못 고쳐도 나머지 금칙어로 계속 검사합니다. 로그에는 말 대신 번호만 남깁니다.
    private fun toRule(word: BannedWord): WordRule? =
        try {
            WordRule.of(word)
        } catch (_: IllegalArgumentException) {
            log.error("잘못 적은 금칙어를 건너뜀. id={}", word.id)
            null
        }

    private class LoadedRules(val rules: List<WordRule>, val refreshAt: Instant)

    companion object {
        private val log = LoggerFactory.getLogger(WordRuleStore::class.java)
        private const val MAX_WORDS = 1_000
    }
}
