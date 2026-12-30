package com.neup.server.user

import org.slf4j.LoggerFactory
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Component

// 운영자나 늪의 공식 계정인 척해 다른 사람을 속이는 닉네임을 찾습니다.
// 닉네임은 드물게 바꾸고 표가 작아, 운영자가 고치면 바로 적용되게 기억해 두지 않고 그때마다 읽습니다.
@Component
class ImpersonationChecker(private val impersonationWordRepository: ImpersonationWordRepository) {

    fun isImpersonating(nickname: String): Boolean {
        val words = impersonationWordRepository.findEnabled(Limit.of(MAX_WORDS + 1))
        if (words.isEmpty()) log.error("사칭을 막을 말이 없어 늪의 이름만 막음")
        if (words.size > MAX_WORDS) log.error("사칭을 막을 말이 {}개를 넘어 나머지는 쓰지 않음", MAX_WORDS)
        val foldedWords = words.take(MAX_WORDS).groupBy({ it.kind }, { fold(it.word) })
        // 숫자는 글자 사이에 끼워 넣은 경우("운1영자")와 글자 대신 쓴 경우("adm1n")를 모두 봅니다.
        val withoutDigits = fold(nickname.filterNot { it in '0'..'9' })
        val folded = fold(nickname)
        return isServiceName(folded) || looksOfficial(withoutDigits, foldedWords) || looksOfficial(folded, foldedWords)
    }

    // "늪2026"처럼 숫자를 붙인 이름은 공식 계정으로 보이지 않아 막지 않습니다.
    private fun isServiceName(folded: String): Boolean =
        folded.isNotEmpty() && withoutServiceNames(folded).isEmpty()

    private fun looksOfficial(folded: String, words: Map<ImpersonationWordKind, List<String>>): Boolean {
        val exceptions = words[ImpersonationWordKind.EXCEPTION].orEmpty()
        val text = exceptions.fold(folded) { remaining, word -> remaining.replace(word, " ") }
        if (words[ImpersonationWordKind.ALWAYS].orEmpty().any { it in text }) return true
        if (SERVICE_NAMES.none { it in text }) return false
        val rest = withoutServiceNames(text)
        return words[ImpersonationWordKind.WITH_SERVICE_NAME].orEmpty().any { it in rest }
    }

    private fun withoutServiceNames(folded: String): String =
        SERVICE_NAMES.fold(folded) { remaining, name -> remaining.replace(name, "") }

    // 눈으로 구분하기 어려운 글자를 하나로 모읍니다. 소문자 l과 대문자 I, 숫자 1은 모두 i로 봅니다.
    private fun fold(text: String): String =
        text.lowercase().filterNot { it == '_' }.map { SIMILAR_LETTERS[it] ?: it }.joinToString("")

    companion object {
        private val log = LoggerFactory.getLogger(ImpersonationChecker::class.java)
        private const val MAX_WORDS = 1_000
        private val SERVICE_NAMES = listOf("늪", "neup")
        private val SIMILAR_LETTERS =
            mapOf('0' to 'o', '1' to 'i', 'l' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't')
    }
}
