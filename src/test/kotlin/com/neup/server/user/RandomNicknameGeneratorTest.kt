package com.neup.server.user

import jakarta.validation.Validation
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RandomNicknameGeneratorTest {

    private val generator = RandomNicknameGenerator()

    @Test
    fun `만든 닉네임은 모두 사용자가 정할 때와 같은 규칙에 맞는다`() {
        Validation.buildDefaultValidatorFactory().use { factory ->
            repeat(5_000) {
                val nickname = generator.generate()
                assertEquals(0, factory.validator.validate(UpdateNicknameRequest(nickname)).size, nickname)
            }
        }
    }

    @Test
    fun `부를 때마다 다른 닉네임을 만든다`() {
        val nicknames = List(1_000) { generator.generate() }.toSet()

        assertTrue(nicknames.size > 990)
    }
}
