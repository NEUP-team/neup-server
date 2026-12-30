package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import com.neup.server.user.findOrCreate
import jakarta.servlet.http.Cookie
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.matchesPattern
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class AuthControllerTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val authService: AuthService,
    @Autowired private val userService: UserService,
    @Autowired private val refreshTokenRepository: RefreshTokenRepository
) {

    @Test
    fun `리프레시 쿠키로 액세스 토큰과 새 리프레시 쿠키를 받는다`() {
        val oldToken = authService.issueRefreshToken(newUserId())

        val result = mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(oldToken)) }.andExpect {
            status { isOk() }
            jsonPath("$.accessToken") { isNotEmpty() }
            jsonPath("$.expiresAt") { value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*Z")) }
            header { string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")) }
        }.andReturn()

        val newToken = cookieValue(result.response.getHeader(HttpHeaders.SET_COOKIE))
        assertNotEquals(oldToken, newToken)
    }

    @Test
    fun `받은 액세스 토큰으로 로그인이 필요한 요청을 보낼 수 있다`() {
        val accessToken = authService.refresh(authService.issueRefreshToken(newUserId())).accessToken.value

        mockMvc.post("/api/v1/unknown") { header(HttpHeaders.AUTHORIZATION, "Bearer $accessToken") }.andExpect {
            status { isNotFound() }
        }
    }

    @Test
    fun `리프레시 쿠키가 없으면 401 INVALID_REFRESH_TOKEN으로 응답한다`() {
        mockMvc.post("/api/v1/auth/refresh").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("INVALID_REFRESH_TOKEN") }
        }
    }

    @Test
    fun `모르는 리프레시 토큰은 401로 응답하고 쿠키를 비운다`() {
        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie("unknown-token")) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("INVALID_REFRESH_TOKEN") }
            header { string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")) }
        }
    }

    @Test
    fun `만료된 리프레시 토큰은 401로 응답하고 지운다`() {
        val userId = newUserId()
        val rawToken = TokenHasher.newToken()
        val expired = Instant.now().minusSeconds(60)
        refreshTokenRepository.save(RefreshToken(userId, TokenHasher.hash(rawToken), expired, expired.minusSeconds(60)))

        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(rawToken)) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("INVALID_REFRESH_TOKEN") }
        }
        assertNull(findStored(rawToken))
    }

    @Test
    fun `한 번 쓴 리프레시 토큰은 다시 쓸 수 없다`() {
        val oldToken = authService.issueRefreshToken(newUserId())
        val newToken = authService.refresh(oldToken).refreshToken

        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(oldToken)) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("INVALID_REFRESH_TOKEN") }
        }
        // 거의 동시에 다시 쓴 경우라 새 토큰은 그대로 쓸 수 있습니다.
        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(newToken)) }.andExpect {
            status { isOk() }
        }
    }

    @Test
    fun `두 탭이 동시에 재발급하면 늦은 쪽은 401을 받고 새 쿠키를 지우지 않는다`() {
        val oldToken = authService.issueRefreshToken(newUserId())
        val start = CountDownLatch(1)

        val responses = Executors.newFixedThreadPool(2).use { tabs ->
            val requests = List(2) {
                tabs.submit<MockHttpServletResponse> {
                    start.await()
                    mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(oldToken)) }.andReturn().response
                }
            }
            start.countDown()
            requests.map { it.get(30, TimeUnit.SECONDS) }
        }

        assertEquals(listOf(200, 401), responses.map { it.status }.sorted())
        val succeeded = responses.first { it.status == 200 }
        val rejected = responses.first { it.status == 401 }
        assertNull(rejected.getHeader(HttpHeaders.SET_COOKIE))
        val newToken = cookieValue(succeeded.getHeader(HttpHeaders.SET_COOKIE))
        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(newToken)) }.andExpect {
            status { isOk() }
        }
    }

    @Test
    fun `한참 뒤 이미 쓴 토큰이 다시 오면 탈취로 보고 그 사람의 로그인을 모두 끊는다`() {
        val userId = newUserId()
        val oldToken = authService.issueRefreshToken(userId)
        val newToken = authService.refresh(oldToken).refreshToken
        val otherDeviceToken = authService.issueRefreshToken(userId)
        val used = findStored(oldToken)
        assertNotNull(used)
        used.markUsed(Instant.now().minusSeconds(60))
        refreshTokenRepository.save(used)

        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(oldToken)) }.andExpect {
            status { isUnauthorized() }
            header { string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")) }
        }
        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(newToken)) }.andExpect {
            status { isUnauthorized() }
        }
        mockMvc.post("/api/v1/auth/refresh") { cookie(refreshCookie(otherDeviceToken)) }.andExpect {
            status { isUnauthorized() }
        }
    }

    @Test
    fun `로그아웃하면 리프레시 토큰을 지우고 가입 대기 쿠키까지 비운다`() {
        val token = authService.issueRefreshToken(newUserId())

        val cookies = mockMvc.post("/api/v1/auth/logout") { cookie(refreshCookie(token)) }.andExpect {
            status { isNoContent() }
        }.andReturn().response.getHeaders(HttpHeaders.SET_COOKIE)

        assertEquals(listOf("refresh_token", "signup_ticket"), cookies.map { it.substringBefore("=") })
        assertTrue(cookies.all { "Max-Age=0" in it })
        assertNull(findStored(token))
    }

    @Test
    fun `쿠키 없이 로그아웃해도 204로 응답한다`() {
        mockMvc.post("/api/v1/auth/logout").andExpect {
            status { isNoContent() }
        }
    }

    private fun newUserId(): Long = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id

    private fun refreshCookie(value: String) = Cookie(RefreshTokenCookie.NAME, value)

    private fun cookieValue(setCookie: String?): String =
        setCookie.orEmpty().substringAfter("${RefreshTokenCookie.NAME}=").substringBefore(";")

    private fun findStored(rawToken: String): RefreshToken? =
        refreshTokenRepository.findAll().firstOrNull { it.tokenHash == TokenHasher.hash(rawToken) }
}
