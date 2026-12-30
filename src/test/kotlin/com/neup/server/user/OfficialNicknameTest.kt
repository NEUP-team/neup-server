package com.neup.server.user

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class OfficialNicknameTest {

    @Test
    fun `운영자로 보이는 말이 들어 있으면 막는다`() {
        assertImpersonating(
            "운영자", "늪운영자", "늪운영진", "운영팀", "관리자", "진짜관리자", "관리팀", "고객센터", "고객지원", "공식계정", "어드민",
            "admin", "sysadmin", "moderator"
        )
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
            "ADMIN", "a_d_m_i_n", "운_영_자", "운1영2자3", "늪1공2식3", "n3up", "adm1n", "admln", "4dmin", "m0derator", "mod3rator",
            "neup0fficia1", "neupofficiaI", "neup5taff", "neup7eam", "N3UP_team"
        )
    }

    @Test
    fun `평범한 닉네임은 막지 않는다`() {
        val nicknames = listOf(
            "늪지기", "늪에빠진수달", "늪2026", "늪_12345678", "neup2026", "늪지원", "neupane", "모카", "매니저", "공식덕후", "아이유공식", "operator", "team7", "helpme",
            "badminton", "Badminton_1", "운영", "관리왕", "고객", "1234", "__"
        )

        assertEquals(emptyList(), nicknames.filter(OfficialNickname::isImpersonating))
    }

    @Test
    fun `배드민턴을 붙여도 운영자로 보이는 말은 막는다`() {
        assertImpersonating("badminton운영자", "늪badminton팀")
    }

    @Test
    fun `서버가 붙이는 임의 닉네임은 막지 않는다`() {
        val nicknames = List(5_000) { RandomNicknameGenerator().generate() }

        assertEquals(emptyList(), nicknames.filter(OfficialNickname::isImpersonating))
    }

    private fun assertImpersonating(vararg nicknames: String) {
        assertEquals(emptyList(), nicknames.filterNot(OfficialNickname::isImpersonating))
    }
}
