package com.neup.server.moderation

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.text.Normalizer
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// 저장소가 공개라 실제 금칙어 대신 지어낸 말로 확인합니다.
class WordCheckerTest {

    private val wordRuleStore = mock(WordRuleStore::class.java)
    private val wordChecker = WordChecker(wordRuleStore)

    @BeforeEach
    fun setUp() {
        useWords(
            BannedWord(BannedWordAction.BLOCK, "가짜", "금지어(?!사전)"),
            BannedWord(BannedWordAction.BLOCK, "광고", "비밀.{0,5}판매"),
            BannedWord(BannedWordAction.REVIEW, "애매", "애매어")
        )
    }

    @Test
    fun `막는 말, 확인할 말, 괜찮은 말을 나누고 종류를 남긴다`() {
        assertEquals(CheckOutcome(CheckLevel.BLOCK, listOf("금칙어 가짜")), wordChecker.check(listOf("이 금지어")))
        assertEquals(CheckOutcome(CheckLevel.REVIEW, listOf("금칙어 애매")), wordChecker.check(listOf("이 애매어")))
        assertEquals(CheckOutcome.PASS, wordChecker.check(listOf("금지어사전", "뜨개질", "")))
    }

    @Test
    fun `여러 칸 가운데 하나만 걸려도 막고, 막는 말의 종류만 남긴다`() {
        val outcome = wordChecker.check(listOf("뜨개질", "애매어", "금지어", "비밀 물건 판매"))

        assertEquals(CheckOutcome(CheckLevel.BLOCK, listOf("금칙어 가짜", "금칙어 광고")), outcome)
    }

    @Test
    fun `모음 ㅏ가 든 말도 풀어 쓴 자모를 합친다`() {
        assertTrue("가나다" in WordVariants.of("ㄱㅏㄴㅏㄷㅏ"))
        assertTrue("간다" in WordVariants.of("ㄱㅏㄴㄷㅏ"))
    }

    @Test
    fun `글자를 바꾸거나 기호, 띄어쓰기, 줄바꿈을 끼워 넣어도 막는다`() {
        listOf(
            "금1지어",
            "금.지!어",
            "금\u200b지어",
            "ㄱㅡㅁㅈㅣㅇㅓ",
            "ㄱㅡㅁㅈ1ㅇㅓ",
            "금 지 어",
            Normalizer.normalize("금지어", Normalizer.Form.NFD),
            "비밀\n판매"
        ).forEach { text -> assertEquals(CheckLevel.BLOCK, levelOf(text), text) }
    }

    @Test
    fun `이어진 두 낱말이 금칙어처럼 보여도 띄어 썼으면 통과시킨다`() {
        listOf("요금 지어낸 이야기", "2026년 1월 1일, 3번째 공연!").forEach { text ->
            assertEquals(CheckLevel.PASS, levelOf(text), text)
        }
    }

    @Test
    fun `끝없이 도는 정규식은 건너뛰고 나머지 금칙어로 검사한다`() {
        useWords(
            BannedWord(BannedWordAction.BLOCK, "느림", "(가+)+나"),
            BannedWord(BannedWordAction.BLOCK, "가짜", "금지어")
        )
        val startedAt = System.nanoTime()

        val outcome = wordChecker.check(listOf("가".repeat(195) + " 금지어"))

        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
        assertEquals(CheckOutcome(CheckLevel.BLOCK, listOf("금칙어 가짜")), outcome)
        assertTrue(elapsedMillis < 1_000, "${elapsedMillis}ms")
    }

    @Test
    fun `쓸 금칙어가 없으면 통과가 아니라 검사하지 못한 것으로 본다`() {
        useWords()

        val outcome = wordChecker.check(listOf("뜨개질"))

        assertEquals(CheckOutcome(CheckLevel.REVIEW, listOf("금칙어 검사 못 함"), isFullyChecked = false), outcome)
    }

    private fun useWords(vararg words: BannedWord) {
        val rules = words.map { WordRule.of(it) }
        `when`(wordRuleStore.findRules()).thenReturn(rules)
    }

    private fun levelOf(text: String): CheckLevel = wordChecker.check(listOf(text)).level
}
