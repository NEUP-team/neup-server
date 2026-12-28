package com.neup.server.post

import org.junit.jupiter.api.Test
import java.text.Normalizer
import kotlin.test.assertEquals

class PostSearchWordsTest {

    @Test
    fun `띄어쓰기로 나누고 소문자로 바꾸고 겹치는 단어를 뺀다`() {
        assertEquals(listOf("new", "jeans"), PostSearchWords.of("  New　Jeans\u00A0NEW "))
    }

    @Test
    fun `자모가 풀린 한글은 합친다`() {
        val decomposed = Normalizer.normalize("뜨개질", Normalizer.Form.NFD)
        assertEquals(listOf("뜨개질"), PostSearchWords.of(decomposed))
    }

    @Test
    fun `공백뿐이면 단어가 없다`() {
        listOf("", "  ", "　", "\u00A0").forEach { assertEquals(emptyList(), PostSearchWords.of(it)) }
    }
}
