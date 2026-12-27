package com.neup.server.moderation

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Import
import org.springframework.dao.QueryTimeoutException
import org.springframework.data.domain.Limit
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

@SpringBootTest
@ExtendWith(OutputCaptureExtension::class)
@Import(TestcontainersConfiguration::class)
class WordRuleStoreTest(
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val bannedWordRepository: BannedWordRepository,
    @Autowired private val transactionTemplate: TransactionTemplate,
    @Autowired properties: ContentCheckProperties
) {
    private val clock = mock(Clock::class.java)
    private val properties = properties.copy(wordRefreshInterval = Duration.ofMinutes(1))
    private val startedAt = Instant.parse("2026-12-27T00:00:00Z")

    @BeforeEach
    fun setUp() {
        jdbcTemplate.update("delete from banned_words")
        `when`(clock.instant()).thenReturn(startedAt)
    }

    @Test
    fun `표를 고치면 1분 뒤부터 적용한다`() {
        insertWord("금지어")
        val store = newStore(bannedWordRepository)
        assertEquals(1, store.findRules().size)

        insertWord("새금지어")
        `when`(clock.instant()).thenReturn(startedAt.plusSeconds(59))
        assertEquals(1, store.findRules().size)

        `when`(clock.instant()).thenReturn(startedAt.plusSeconds(60))
        assertEquals(2, store.findRules().size)
    }

    @Test
    fun `잘못 적은 줄은 건너뛰고 말 대신 번호만 로그에 남긴다`(output: CapturedOutput) {
        insertWord("금지어")
        insertWord("(닫지않은괄호")
        insertWord("모든글을막는말|")

        val rules = newStore(bannedWordRepository).findRules()

        assertEquals(1, rules.size)
        assertContains(output.all, "잘못 적은 금칙어를 건너뜀. id=")
        assertFalse(output.all.contains("닫지않은괄호"))
        assertFalse(output.all.contains("모든글을막는말"))
    }

    @Test
    fun `다시 읽지 못하면 전에 읽은 목록을 쓴다`() {
        val repository = mock(BannedWordRepository::class.java)
        val store = newStore(repository)
        val word = BannedWord(BannedWordAction.BLOCK, "시험", "금지어")
        `when`(repository.findEnabled(Limit.of(1_001))).thenReturn(listOf(word))
        store.findRules()

        doThrow(QueryTimeoutException("시험")).`when`(repository).findEnabled(Limit.of(1_001))
        `when`(clock.instant()).thenReturn(startedAt.plusSeconds(60))

        assertEquals(1, store.findRules().size)
    }

    @Test
    fun `한 번도 읽지 못했으면 검사 없이 넘어가지 않고 실패한다`() {
        val repository = mock(BannedWordRepository::class.java)
        doThrow(QueryTimeoutException("시험")).`when`(repository).findEnabled(Limit.of(1_001))

        assertFailsWith<QueryTimeoutException> { newStore(repository).findRules() }
    }

    private fun newStore(repository: BannedWordRepository): WordRuleStore =
        WordRuleStore(repository, properties, transactionTemplate, clock)

    private fun insertWord(pattern: String) {
        jdbcTemplate.update("insert into banned_words (category, pattern) values ('시험', ?)", pattern)
    }
}
