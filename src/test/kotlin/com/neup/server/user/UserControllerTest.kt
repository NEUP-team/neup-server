package com.neup.server.user

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import org.hamcrest.Matchers.matchesPattern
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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class UserControllerTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userService: UserService,
    @Autowired private val accessTokenProvider: AccessTokenProvider
) {

    @Test
    fun `처음 로그인한 사람의 내 정보는 임의 닉네임이고 아직 확정하지 않은 상태다`() {
        val userId = newUserId()

        mockMvc.get("/api/v1/users/me") { bearer(userId) }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(userId) }
            jsonPath("$.nickname") { value(matchesPattern("^[가-힣a-zA-Z0-9_]{2,12}$")) }
            jsonPath("$.isNicknameConfirmed") { value(false) }
        }
    }

    @Test
    fun `임의 닉네임을 그대로 저장하면 확정한 상태가 된다`() {
        val userId = newUserId()
        val temporaryNickname = assertNotNull(userService.getMe(userId).nickname)

        patchNickname(userId, temporaryNickname).andExpect {
            status { isOk() }
            jsonPath("$.nickname") { value(temporaryNickname) }
            jsonPath("$.isNicknameConfirmed") { value(true) }
        }
        mockMvc.get("/api/v1/users/me") { bearer(userId) }.andExpect {
            jsonPath("$.isNicknameConfirmed") { value(true) }
        }
    }

    @Test
    fun `닉네임 저장에 실패하면 확정하지 않은 상태 그대로다`() {
        val userId = newUserId()
        val takenNickname = uniqueNickname()
        patchNickname(newUserId(), takenNickname)

        patchNickname(userId, takenNickname).andExpect { status { isConflict() } }
        patchNickname(userId, "늪 지기").andExpect { status { isBadRequest() } }

        assertEquals(false, userService.getMe(userId).isNicknameConfirmed)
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

    @Test
    fun `운영자를 사칭하는 닉네임은 400으로 거절하고 저장하지 않는다`() {
        val userId = newUserId()
        val nickname = userService.getMe(userId).nickname

        listOf("늪운영자", "늪_운영자1", "NeupOfficial", "Adm1n").forEach { impersonating ->
            patchNickname(userId, impersonating).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("CONTENT_NOT_ALLOWED") }
            }
        }

        val me = userService.getMe(userId)
        assertEquals(nickname, me.nickname)
        assertEquals(false, me.isNicknameConfirmed)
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

    private fun newUserId(): Long = userService.findOrCreate(AuthProvider.KAKAO, UUID.randomUUID().toString()).id

    private fun uniqueNickname(): String = "n" + UUID.randomUUID().toString().replace("-", "").take(10)
}
