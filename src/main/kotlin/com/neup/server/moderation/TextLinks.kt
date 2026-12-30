package com.neup.server.moderation

// 글자 속에 적은 주소를 찾습니다. 뒤에 바로 붙은 조사("evil.com에서")가 주소에 섞이지 않게 영문 주소만 찾습니다.
object TextLinks {

    private const val ADDRESS_CHARACTER = """[a-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]"""
    private val LINK = Regex(
        """https?://$ADDRESS_CHARACTER+|(?<![a-z0-9])(?:[a-z0-9-]+\.){1,126}[a-z]{2,}(?:[:/?#]$ADDRESS_CHARACTER*)?""",
        RegexOption.IGNORE_CASE
    )
    private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)
    private const val CLOSING_CHARACTERS = ".,;:!?'()[]"

    fun find(texts: List<String>): List<String> =
        texts.flatMap { text -> LINK.findAll(text).map { addressOf(it.value) } }.distinct()

    private fun addressOf(value: String): String {
        val address = value.trimEnd { it in CLOSING_CHARACTERS }
        return if (SCHEME.containsMatchIn(address)) address else "http://$address"
    }
}
