package com.neup.server.moderation

import java.text.Normalizer

// 금칙어를 피하려고 글자 사이에 기호를 넣거나 자모로 풀거나 한 글자씩 띄어 쓴 말을 되돌립니다.
object WordVariants {

    private const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private const val FINALS = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
    private const val FIRST_SYLLABLE = 0xAC00

    private val LINE_BREAK = Regex("""\R""")
    private val INVISIBLE = Regex("[\\u200b-\\u200f\\ufeff]")
    private val VOWEL_LOOKALIKE = Regex("(?<=[ㄱ-ㅎ])[l1|!](?![0-9])")
    private val INSERTED_SYMBOLS = Regex("""(?U)(?<=[가-힣ㄱ-ㅣ])[^가-힣ㄱ-ㅣa-z\s]+(?=[가-힣ㄱ-ㅣ])""")
    private val SPACED_LETTERS = Regex("""(?U)(?<!\S)\S(?: \S(?!\S)){2,}""")

    fun of(text: String): Set<String> {
        val singleLine = text.replace(LINE_BREAK, " ")
        val base = Normalizer.normalize(singleLine, Normalizer.Form.NFC).replace(INVISIBLE, "").lowercase()
        // 띄어쓰기까지 없애면 이어진 두 낱말이 금칙어로 보일 수 있어 그대로 둡니다.
        val squeezed = composeJamo(base.replace(VOWEL_LOOKALIKE, "ㅣ").replace(INSERTED_SYMBOLS, ""))
        val joined = squeezed.replace(SPACED_LETTERS) { it.value.replace(" ", "") }
        return setOf(base, squeezed, joined)
    }

    private fun composeJamo(text: String): String {
        val composed = StringBuilder()
        var index = 0
        while (index < text.length) {
            val initial = INITIALS.indexOf(text[index])
            val vowel = vowelAt(text, index + 1)
            if (initial < 0 || vowel < 0) {
                composed.append(text[index])
                index += 1
                continue
            }
            index += 2
            val final = if (vowelAt(text, index + 1) < 0) finalAt(text, index) else 0
            if (final > 0) index += 1
            val syllable = FIRST_SYLLABLE + (initial * VOWELS.length + vowel) * (FINALS.length + 1) + final
            composed.append(syllable.toChar())
        }
        return composed.toString()
    }

    private fun vowelAt(text: String, index: Int): Int = text.getOrNull(index)?.let { VOWELS.indexOf(it) } ?: -1

    private fun finalAt(text: String, index: Int): Int = text.getOrNull(index)?.let { FINALS.indexOf(it) + 1 } ?: 0
}
