package com.neup.server.moderation

import java.util.regex.Pattern

class WordRule private constructor(
    val id: Long,
    val action: BannedWordAction,
    val category: String,
    private val pattern: Pattern
) {

    fun matches(text: String): Boolean = pattern.matcher(LimitedText(text, IntArray(1))).find()

    // 잘못 쓴 정규식은 짧은 글에서도 끝없이 돌 수 있어, 글자를 읽는 횟수로 멈춥니다.
    private class LimitedText(
        private val text: CharSequence,
        private val readCount: IntArray
    ) : CharSequence {

        override val length: Int
            get() = text.length

        override fun get(index: Int): Char {
            readCount[0] += 1
            if (readCount[0] > MAX_READS) throw RuleTooSlowException()
            return text[index]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            LimitedText(text.subSequence(startIndex, endIndex), readCount)
    }

    class RuleTooSlowException : RuntimeException()

    companion object {
        private const val MAX_READS = 200_000

        // 띄어쓰기로 보이는 모든 문자를 공백으로 보게 합니다.
        // 빈 글에도 걸리는 말(끝에 |가 남은 정규식 등)은 모든 글을 막으므로 받지 않습니다.
        fun of(word: BannedWord): WordRule {
            val pattern = Pattern.compile(word.pattern, Pattern.UNICODE_CHARACTER_CLASS)
            require(!pattern.matcher("").find()) { "빈 글에도 걸리는 금칙어입니다." }
            return WordRule(word.id, word.action, word.category, pattern)
        }
    }
}
