package com.neup.server.user

import org.springframework.stereotype.Component
import kotlin.random.Random

// 이메일이나 계정 이름을 쓰면 글과 댓글에서 누구인지 드러나므로, 사용자 정보와 관계없는 단어와 숫자로만 만듭니다.
@Component
class RandomNicknameGenerator {

    fun generate(): String {
        val number = Random.nextInt(MIN_NUMBER, MAX_NUMBER + 1)
        return ADJECTIVES.random() + NOUNS.random() + number
    }

    companion object {
        private const val MIN_NUMBER = 1000
        private const val MAX_NUMBER = 9999
        private val ADJECTIVES = listOf(
            "포근한", "느긋한", "다정한", "씩씩한", "반짝이는", "수줍은", "용감한", "상냥한", "명랑한", "차분한",
            "엉뚱한", "산뜻한", "말랑한", "든든한", "영리한", "신나는", "조용한", "졸린", "작은", "푸른"
        )
        private val NOUNS = listOf(
            "수달", "고래", "여우", "토끼", "다람쥐", "고양이", "강아지", "펭귄", "부엉이", "개구리",
            "거북이", "오리", "사슴", "판다", "너구리", "참새", "돌고래", "두더지", "고슴도치", "해달"
        )
    }
}
