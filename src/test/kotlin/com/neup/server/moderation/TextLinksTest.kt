package com.neup.server.moderation

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextLinksTest {

    @Test
    fun `주소 앞뒤의 글자와 문장 부호를 떼고 찾는다`() {
        val found = mapOf(
            "https://evil.example/a?b=1&c=%20#d 보세요" to "https://evil.example/a?b=1&c=%20#d",
            "여기https://evil.example/a에서" to "https://evil.example/a",
            "(HTTPS://Evil.example/a)." to "HTTPS://Evil.example/a",
            "evil.example에서 봐요" to "http://evil.example",
            "늪evil.example/login?a=1!" to "http://evil.example/login?a=1",
            "www.evil-site.co.kr:8080/x" to "http://www.evil-site.co.kr:8080/x",
            "evil.example." to "http://evil.example",
            "a.a.a.a.a.a.a.a.a.a.a.evil.example" to "http://a.a.a.a.a.a.a.a.a.a.a.evil.example",
            "http://203.0.113.7/a" to "http://203.0.113.7/a"
        )

        found.forEach { (text, link) -> assertEquals(listOf(link), TextLinks.find(listOf(text)), text) }
    }

    @Test
    fun `주소가 아니면 찾지 않는다`() {
        val texts = listOf("", "3.5만 명", "정말...좋아요", "1.2.3", "ㅋ.ㅋ", "끝.다음", "a.b", "http 주소")

        assertEquals(emptyList(), TextLinks.find(texts))
    }

    @Test
    fun `여러 글에서 겹치지 않게 찾는다`() {
        val texts = listOf("a.example b.example", "http://a.example, c.example")

        assertEquals(listOf("http://a.example", "http://b.example", "http://c.example"), TextLinks.find(texts))
    }

    @Test
    fun `일부러 길게 꼬아 놓은 글도 금방 끝난다`() {
        val startedAt = System.nanoTime()

        TextLinks.find(listOf("a.".repeat(5_000), "a-".repeat(5_000), "a.1".repeat(5_000)))

        assertTrue(System.nanoTime() - startedAt < 2_000_000_000)
    }
}
