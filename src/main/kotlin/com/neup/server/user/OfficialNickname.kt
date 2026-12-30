package com.neup.server.user

// 운영자나 늪의 공식 계정인 척해 다른 사람을 속이는 닉네임을 찾습니다.
object OfficialNickname {

    // 아래 목록을 만들 때 쓰므로 가장 먼저 둡니다.
    private val SIMILAR_LETTERS =
        mapOf('0' to 'o', '1' to 'i', 'l' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't')

    // 늪의 이름이 없어도 운영자로 보이는 말입니다.
    private val OPERATOR_WORDS = listOf(
        "운영자", "운영진", "운영팀", "관리자", "관리팀", "고객센터", "고객지원", "공식계정", "어드민", "admin", "moderator"
    ).map(::fold)

    // 혼자 쓰면 평범하지만 늪의 이름과 함께 쓰면 운영자나 공식 계정으로 보이는 말입니다.
    private val ROLE_WORDS = listOf(
        "공식", "운영", "관리", "매니저", "스태프", "스탭", "직원", "대표", "개발자", "본사", "고객", "상담", "공지", "안내", "알림", "팀",
        "official", "operator", "manager", "staff", "support", "service", "team", "help", "master", "notice"
    ).map(::fold)

    private val SERVICE_NAMES = listOf("늪", "neup").map(::fold)

    // "admin"이 들어 있지만 운영자와 관계없는 취미 이름입니다.
    private val HARMLESS_WORD = fold("badminton")

    fun isImpersonating(nickname: String): Boolean {
        // 숫자는 글자 사이에 끼워 넣은 경우("운1영자")와 글자 대신 쓴 경우("adm1n")를 모두 봅니다.
        val withoutDigits = fold(nickname.filterNot { it in '0'..'9' })
        val folded = fold(nickname)
        return isServiceName(folded) || looksOfficial(withoutDigits) || looksOfficial(folded)
    }

    // "늪2026"처럼 숫자를 붙인 이름은 공식 계정으로 보이지 않아 막지 않습니다.
    private fun isServiceName(folded: String): Boolean =
        folded.isNotEmpty() && withoutServiceNames(folded).isEmpty()

    private fun looksOfficial(folded: String): Boolean {
        val text = folded.replace(HARMLESS_WORD, " ")
        if (OPERATOR_WORDS.any { it in text }) return true
        if (SERVICE_NAMES.none { it in text }) return false
        return ROLE_WORDS.any { it in withoutServiceNames(text) }
    }

    private fun withoutServiceNames(folded: String): String =
        SERVICE_NAMES.fold(folded) { remaining, name -> remaining.replace(name, "") }

    // 눈으로 구분하기 어려운 글자를 하나로 모읍니다. 소문자 l과 대문자 I, 숫자 1은 모두 i로 봅니다.
    private fun fold(text: String): String =
        text.lowercase().filterNot { it == '_' }.map { SIMILAR_LETTERS[it] ?: it }.joinToString("")
}
