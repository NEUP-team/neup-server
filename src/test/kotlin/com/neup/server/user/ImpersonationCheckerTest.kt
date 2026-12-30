package com.neup.server.user

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.Limit
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// 표를 고치는 테스트가 다른 테스트의 닉네임에 영향을 주지 않게 되돌립니다.
@SpringBootTest
@Transactional
@ExtendWith(OutputCaptureExtension::class)
@Import(TestcontainersConfiguration::class)
class ImpersonationCheckerTest(
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val impersonationChecker: ImpersonationChecker
) {

    @Test
    fun `운영자로 보이는 말이 들어 있으면 막는다`(output: CapturedOutput) {
        assertImpersonating(
            "운영자", "늪운영자", "늪운영진", "운영팀", "관리자", "진짜관리자", "관리팀", "고객센터", "고객지원", "공식계정", "어드민",
            "admin", "sysadmin", "moderator"
        )
        assertFalse(output.all.contains("사칭을 막을 말이"))
    }

    @Test
    fun `늪의 이름만 쓰거나 공식 계정 같은 말과 함께 쓰면 막는다`() {
        assertImpersonating(
            "늪_", "늪늪", "neup", "늪neup", "늪공식", "공식늪", "늪운영", "늪관리", "늪매니저", "늪스태프", "늪스탭", "늪직원", "늪대표",
            "늪개발자", "늪본사", "늪고객", "늪상담", "늪공지", "늪안내", "늪알림", "늪팀", "neup공식",
            "neupofficial", "neupoperator", "neupmanager", "neupstaff", "neupsupport", "neupservice", "neupteam", "neuphelp",
            "neupmaster", "neupnotice"
        )
    }

    @Test
    fun `대소문자, 밑줄, 숫자로 바꿔 써도 막는다`() {
        assertImpersonating(
            "ADMIN", "a_d_m_i_n", "운_영_자", "운1영2자3", "늪1공2식3", "n3up", "adm1n", "admln", "4dmin", "m0derator",
            "mod3rator", "neup0fficia1", "neupofficiaI", "neup5taff", "neup7eam", "N3UP_team"
        )
    }

    @Test
    fun `평범한 닉네임은 막지 않는다`() {
        val nicknames = listOf(
            "늪지기", "늪에빠진수달", "늪2026", "늪_12345678", "neup2026", "늪지원", "neupane", "모카", "매니저", "공식덕후",
            "아이유공식", "operator", "team7", "helpme", "badminton", "Badminton_1", "운영", "관리왕", "고객", "1234", "__"
        )

        assertEquals(emptyList(), nicknames.filter(impersonationChecker::isImpersonating))
    }

    @Test
    fun `배드민턴을 붙여도 운영자로 보이는 말은 막는다`() {
        assertImpersonating("badminton운영자", "늪badminton팀")
    }

    @Test
    fun `서버가 붙이는 임의 닉네임은 막지 않는다`() {
        val nicknames = List(200) { RandomNicknameGenerator().generate() }

        assertEquals(emptyList(), nicknames.filter(impersonationChecker::isImpersonating))
    }

    @Test
    fun `표를 고치면 바로 적용한다`() {
        assertFalse(impersonationChecker.isImpersonating("진짜총책임"))
        insertWord("ALWAYS", "총책임")
        insertWord("WITH_SERVICE_NAME", "Leader")
        insertWord("EXCEPTION", "관리자의하루")

        assertImpersonating("진짜총책임", "neup_leader")
        assertFalse(impersonationChecker.isImpersonating("leader"))
        assertFalse(impersonationChecker.isImpersonating("관리자의하루"))

        jdbcTemplate.update("update impersonation_words set is_enabled = false where word = '총책임'")
        assertFalse(impersonationChecker.isImpersonating("진짜총책임"))
    }

    @Test
    fun `표가 비면 알 수 있게 로그를 남기고 늪의 이름은 계속 막는다`(output: CapturedOutput) {
        jdbcTemplate.update("delete from impersonation_words")

        assertTrue(impersonationChecker.isImpersonating("neup"))
        assertFalse(impersonationChecker.isImpersonating("늪운영자"))
        assertContains(output.all, "사칭을 막을 말이 없어")
    }

    @Test
    fun `말이 1000개를 넘으면 나머지는 쓰지 않고 로그를 남긴다`(output: CapturedOutput) {
        val repository = mock(ImpersonationWordRepository::class.java)
        val words = List(999) { ImpersonationWord(ImpersonationWordKind.ALWAYS, "채우는말") } +
            ImpersonationWord(ImpersonationWordKind.ALWAYS, "천번째")
        `when`(repository.findEnabled(Limit.of(1_001))).thenReturn(words)
        val checker = ImpersonationChecker(repository)
        assertTrue(checker.isImpersonating("천번째"))
        assertFalse(output.all.contains("1000개를 넘어"))

        val tooManyWords = words + ImpersonationWord(ImpersonationWordKind.ALWAYS, "넘친말")
        `when`(repository.findEnabled(Limit.of(1_001))).thenReturn(tooManyWords)
        assertTrue(checker.isImpersonating("천번째"))
        assertFalse(checker.isImpersonating("넘친말"))
        assertContains(output.all, "1000개를 넘어")
    }

    @Test
    fun `모든 닉네임이 막힐 수 있는 말은 표에 넣을 수 없다`() {
        val invalidWords = listOf(
            "ALWAYS" to "a", "EXCEPTION" to "늪", "ALWAYS" to "", "ALWAYS" to "__", "ALWAYS" to "12", "WITH_SERVICE_NAME" to " ",
            "UNKNOWN" to "총책임", "ALWAYS" to "ADMIN"
        )

        assertAll(invalidWords.map { (kind, word) -> { assertNotInserted(kind, word) } })
    }

    // 실패한 저장이 바깥 트랜잭션을 망가뜨리지 않게 저장 지점으로 되돌립니다.
    private fun assertNotInserted(kind: String, word: String) {
        jdbcTemplate.execute("savepoint before_insert")
        assertFailsWith<DataIntegrityViolationException>("$kind '$word'") { insertWord(kind, word) }
        jdbcTemplate.execute("rollback to savepoint before_insert")
    }

    private fun insertWord(kind: String, word: String) {
        jdbcTemplate.update("insert into impersonation_words (kind, word) values (?, ?)", kind, word)
    }

    private fun assertImpersonating(vararg nicknames: String) {
        assertEquals(emptyList(), nicknames.filterNot(impersonationChecker::isImpersonating))
    }
}
