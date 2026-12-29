package com.neup.server.post

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PostSearchLabelTest {

    @Test
    fun `종류와 포인트를 한글 이름으로 찾는다`() {
        val labels = listOf(
            "아이돌", "캐릭터", "취미", "굿즈",
            "성장서사", "반전매력", "압도적실력", "관계성", "귀여움", "손으로만드는재미", "세계관", "위로"
        )

        val expected = PostCategory.entries.map { it.name } + PostHook.entries.map { it.name }
        assertEquals(expected, labels.flatMap { valuesOf(it) })
    }

    @Test
    fun `이름의 앞부분이나 뒤쪽 단어로도 찾는다`() {
        assertEquals(listOf("IDOL"), valuesOf("아이"))
        assertEquals(listOf("TWIST_CHARM"), valuesOf("반전"))
        assertEquals(listOf("TWIST_CHARM"), valuesOf("매력"))
        assertEquals(listOf("HANDMADE_JOY"), valuesOf("만드는재미"))
    }

    @Test
    fun `단어 중간이나 한 글자, 이름보다 긴 말, 값 이름은 맞지 않는다`() {
        listOf("이돌", "으로", "위", "아이유", "아이돌이", "idol").forEach { assertEquals(emptyList(), valuesOf(it), it) }
    }

    @Test
    fun `맞은 단어와 값을 짝으로 준다`() {
        val expected = listOf(PostSearchLabel("귀여움", "CUTENESS"), PostSearchLabel("아이돌", "IDOL"))
        assertEquals(expected, PostSearchLabel.of(listOf("귀여움", "콘서트", "아이돌")))
    }

    // 검색 쿼리는 값만 보고 종류인지 포인트인지 나누지 않습니다.
    @Test
    fun `종류와 포인트에 같은 값이 없다`() {
        assertEquals(emptySet(), PostCategory.entries.map { it.name }.toSet() intersect PostHook.entries.map { it.name }.toSet())
    }

    private fun valuesOf(word: String): List<String> = PostSearchLabel.of(listOf(word)).map { it.value }
}
