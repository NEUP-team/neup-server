package com.neup.server.post

import java.text.Normalizer

object PostSearchWords {

    private val SPACES = Regex("[\\s\\p{Z}]+")

    // 맥에서는 한글 자모가 풀린 채 입력될 수 있어, 저장한 글과 같은 형태로 합친 뒤 나눕니다.
    fun of(keyword: String): List<String> =
        Normalizer.normalize(keyword, Normalizer.Form.NFC)
            .lowercase()
            .split(SPACES)
            .filter { it.isNotEmpty() }
            .distinct()
}
