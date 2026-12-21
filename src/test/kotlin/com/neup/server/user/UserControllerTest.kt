package com.neup.server.user

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class UserControllerTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userService: UserService,
    @Autowired private val accessTokenProvider: AccessTokenProvider
) {

    @Test
    fun `처음 로그인한 사람의 내 정보는 닉네임이 null이다`() {
        val userId = newUserId()

        mockMvc.get("/api/v1/users/me") { bearer(userId) }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(userId) }
            jsonPath("$.nickname") { value(null) }
        }
    }

    @Test
    fun `로그인 없이 내 정보를 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `없는 사용자의 토큰이면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me") { bearer(Long.MAX_VALUE) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `닉네임을 정하면 내 정보에 보인다`() {
        val userId = newUserId()
        val nickname = uniqueNickname()

        patchNickname(userId, nickname).andExpect {
            status { isOk() }
            jsonPath("$.nickname") { value(nickname) }
        }
        mockMvc.get("/api/v1/users/me") { bearer(userId) }.andExpect {
            jsonPath("$.nickname") { value(nickname) }
        }
    }

    @Test
    fun `로그인 없이 닉네임을 바꾸면 401로 응답한다`() {
        mockMvc.patch("/api/v1/users/me") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"nickname":"늪지기"}"""
        }.andExpect {
            status { isUnauthorized() }
        }
    }

    @Test
    fun `규칙에 맞지 않는 닉네임은 400으로 응답한다`() {
        val userId = newUserId()
        val invalidNicknames = listOf("늪", "열세글자가넘는닉네임입니다아", " 늪지기", "늪 지기", "늪지기😀", "늪지기\u200B", "<script>")
        invalidNicknames.forEach { nickname ->
            patchNickname(userId, nickname).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `닉네임이 빠진 요청은 400으로 응답한다`() {
        mockMvc.patch("/api/v1/users/me") {
            bearer(newUserId())
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `다른 사람이 쓰는 닉네임은 대소문자가 달라도 409로 응답한다`() {
        val nickname = uniqueNickname()
        patchNickname(newUserId(), nickname)

        patchNickname(newUserId(), nickname.uppercase()).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("NICKNAME_DUPLICATED") }
        }
    }

    private fun patchNickname(userId: Long, nickname: String) =
        mockMvc.patch("/api/v1/users/me") {
            bearer(userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"nickname":"$nickname"}"""
        }

    private fun MockHttpServletRequestDsl.bearer(userId: Long) {
        header(HttpHeaders.AUTHORIZATION, "Bearer ${accessTokenProvider.issue(userId).value}")
    }

    private fun newUserId(): Long = userService.findOrCreate(AuthProvider.KAKAO, UUID.randomUUID().toString())

    private fun uniqueNickname(): String = "n" + UUID.randomUUID().toString().replace("-", "").take(10)
}
