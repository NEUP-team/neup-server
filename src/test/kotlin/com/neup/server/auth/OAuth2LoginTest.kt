package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.WithdrawalService
import com.neup.server.user.findOrCreate
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken
import org.springframework.security.oauth2.core.oidc.OidcIdToken
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class OAuth2LoginTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val successHandler: OAuth2LoginSuccessHandler,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val refreshTokenRepository: RefreshTokenRepository,
    @Autowired private val withdrawalService: WithdrawalService
) {

    @Test
    fun `구글 로그인 시작은 openid 범위로 구글에 보내고 서명한 쿠키에 요청을 둔다`() {
        mockMvc.get("/oauth2/authorization/google").andExpect {
            status { is3xxRedirection() }
            header { string(HttpHeaders.LOCATION, startsWith("https://accounts.google.com/")) }
            header { string(HttpHeaders.LOCATION, containsString("client_id=test-google-client-id")) }
            header { string(HttpHeaders.LOCATION, containsString("scope=openid")) }
            header { string(HttpHeaders.SET_COOKIE, containsString("oauth2_auth_request=")) }
            header { string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")) }
        }
    }

    @Test
    fun `카카오 로그인 시작은 카카오 인가 주소로 보낸다`() {
        mockMvc.get("/oauth2/authorization/kakao").andExpect {
            status { is3xxRedirection() }
            header { string(HttpHeaders.LOCATION, startsWith("https://kauth.kakao.com/oauth/authorize")) }
            header { string(HttpHeaders.LOCATION, containsString("client_id=test-kakao-client-id")) }
        }
    }

    @Test
    fun `로그인 요청 쿠키 없이 돌아온 콜백은 화면의 실패 주소로 보낸다`() {
        mockMvc.get("/login/oauth2/code/google?code=forged&state=forged").andExpect {
            status { is3xxRedirection() }
            redirectedUrl("http://localhost:8080/login/callback?error=LOGIN_FAILED")
        }
    }

    @Test
    fun `가입한 사람이 로그인하면 리프레시 쿠키를 심어 화면으로 보내고 남은 가입 대기 쿠키는 비운다`() {
        val providerUserId = newMember()

        val response = login(providerUserId)

        assertEquals(CALLBACK_URL, response.redirectedUrl)
        val cookie = setCookie(response, "refresh_token")
        assertTrue(cookie.contains("Path=/api/v1/auth"))
        assertTrue(cookie.contains("HttpOnly"))
        assertTrue(cookie.contains("Secure"))
        assertTrue(cookie.contains("SameSite=Lax"))
        assertTrue(setCookie(response, "signup_ticket").contains("Max-Age=0"))
    }

    @Test
    fun `가입하지 않은 사람이 로그인하면 아무것도 저장하지 않고 가입 대기 쿠키만 심는다`() {
        val providerUserId = UUID.randomUUID().toString()
        val tokenCount = refreshTokenRepository.count()

        repeat(2) {
            val response = login(providerUserId)

            assertEquals("$CALLBACK_URL?signupRequired=true", response.redirectedUrl)
            val cookie = setCookie(response, "signup_ticket")
            assertTrue(cookie.substringAfter("=").substringBefore(";").isNotEmpty())
            assertTrue(cookie.contains("Path=/api/v1/auth"))
            assertTrue(cookie.contains("HttpOnly"))
            assertTrue(cookie.contains("Secure"))
            assertTrue(cookie.contains("SameSite=Lax"))
            assertFalse(cookie.contains("Max-Age"))
            // 전에 로그인한 다른 계정으로 이어지지 않게 비웁니다.
            assertTrue(setCookie(response, "refresh_token").startsWith("refresh_token=; "))
        }

        assertNull(userRepository.findByProviderAndProviderUserId(AuthProvider.KAKAO, providerUserId))
        assertEquals(tokenCount, refreshTokenRepository.count())
    }

    @Test
    fun `같은 사람이 다시 로그인하면 사용자를 새로 만들지 않는다`() {
        val providerUserId = newMember()

        repeat(2) { login(providerUserId) }

        val user = userRepository.findByProviderAndProviderUserId(AuthProvider.KAKAO, providerUserId)
        assertNotNull(user)
        assertEquals(2, refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(user.id).size)
    }

    @Test
    fun `탈퇴한 계정을 되돌린 로그인만 화면 주소에 restored를 붙인다`() {
        val providerUserId = newMember()
        assertEquals(CALLBACK_URL, login(providerUserId).redirectedUrl)
        val user = userRepository.findByProviderAndProviderUserId(AuthProvider.KAKAO, providerUserId)
        assertNotNull(user)
        withdrawalService.withdraw(user.id)

        assertEquals("$CALLBACK_URL?restored=true", login(providerUserId).redirectedUrl)
        assertEquals(CALLBACK_URL, login(providerUserId).redirectedUrl)
    }

    @Test
    fun `리프레시 토큰은 원문이 아니라 해시로 저장한다`() {
        val providerUserId = newMember()

        val rawToken = setCookie(login(providerUserId), "refresh_token").substringAfter("=").substringBefore(";")

        val user = userRepository.findByProviderAndProviderUserId(AuthProvider.KAKAO, providerUserId)
        assertNotNull(user)
        val stored = refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(user.id).single()
        assertEquals(TokenHasher.hash(rawToken), stored.tokenHash)
    }

    private fun newMember(): String {
        val providerUserId = UUID.randomUUID().toString()
        userService.findOrCreate(AuthProvider.KAKAO, providerUserId)
        return providerUserId
    }

    private fun login(providerUserId: String): MockHttpServletResponse {
        val response = MockHttpServletResponse()
        successHandler.onAuthenticationSuccess(MockHttpServletRequest(), response, kakaoLogin(providerUserId))
        return response
    }

    private fun setCookie(response: MockHttpServletResponse, name: String): String =
        response.getHeaders(HttpHeaders.SET_COOKIE).single { it.startsWith("$name=") }

    private fun kakaoLogin(providerUserId: String): OAuth2AuthenticationToken {
        val now = Instant.now()
        val idToken = OidcIdToken("id-token", now, now.plusSeconds(60), mapOf("sub" to providerUserId))
        val authorities = listOf(SimpleGrantedAuthority("OIDC_USER"))
        return OAuth2AuthenticationToken(DefaultOidcUser(authorities, idToken), authorities, "kakao")
    }

    companion object {
        private const val CALLBACK_URL = "http://localhost:8080/login/callback"
    }
}
