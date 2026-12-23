package com.neup.server.common.proxy

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.CookieOAuth2AuthorizationRequestRepository
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.web.util.UriComponentsBuilder
import java.net.URLDecoder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest(
    properties = [
        "neup.proxy.secret=test-proxy-secret-at-least-32-bytes-long",
        "neup.auth.front-url=https://front.example",
        "neup.rate-limit.auth-per-minute=2"
    ]
)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class TrustedProxyFilterTest(@Autowired private val mockMvc: MockMvc) {

    @Test
    fun `프록시로 시작한 구글 로그인은 화면 주소로 돌아온다`() {
        assertEquals(
            "https://front.example/login/oauth2/code/google",
            redirectUriOf("google") { fromProxy("198.51.100.1") }
        )
    }

    @Test
    fun `프록시로 시작한 카카오 로그인은 화면 주소로 돌아온다`() {
        assertEquals(
            "https://front.example/login/oauth2/code/kakao",
            redirectUriOf("kakao") { fromProxy("198.51.100.2") }
        )
    }

    @Test
    fun `비밀 값이 틀리면 서버로 직접 온 로그인으로 본다`() {
        val redirectUri = redirectUriOf("google") {
            with { it.apply { remoteAddr = "198.51.100.3" } }
            header(TrustedProxyFilter.SECRET_HEADER, "wrong-proxy-secret-at-least-32-bytes-long")
            header(TrustedProxyFilter.CLIENT_IP_HEADER, "198.51.100.4")
        }
        assertEquals("http://localhost/login/oauth2/code/google", redirectUri)
    }

    @Test
    fun `로그인 쿠키는 도메인을 정하지 않아 화면 주소에 심긴다`() {
        val cookie = mockMvc.get("/oauth2/authorization/google") { fromProxy("198.51.100.5") }
            .andReturn().response.getHeader(HttpHeaders.SET_COOKIE).orEmpty()
        assertTrue(cookie.startsWith("${CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME}="))
        assertFalse(cookie.contains("Domain", ignoreCase = true))
    }

    @Test
    fun `프록시를 거친 사용자는 IP마다 따로 센다`() {
        repeat(2) { assertEquals(401, refresh { fromProxy("198.51.100.10") }) }
        assertEquals(429, refresh { fromProxy("198.51.100.10") })
        assertEquals(401, refresh { fromProxy("198.51.100.11") })
    }

    @Test
    fun `비밀 값 없이 사용자 IP를 바꿔 보내도 제한을 피하지 못한다`() {
        val statuses = (1..3).map { count ->
            refresh {
                with { it.apply { remoteAddr = "198.51.100.20" } }
                header(TrustedProxyFilter.CLIENT_IP_HEADER, "198.51.100.10$count")
            }
        }
        assertEquals(listOf(401, 401, 429), statuses)
    }

    @Test
    fun `프록시가 IP가 아닌 값을 보내면 연결한 IP로 센다`() {
        val statuses = (1..3).map { count ->
            refresh {
                with { it.apply { remoteAddr = "198.51.100.30" } }
                header(TrustedProxyFilter.SECRET_HEADER, SECRET)
                header(TrustedProxyFilter.CLIENT_IP_HEADER, "unknown-$count")
            }
        }
        assertEquals(listOf(401, 401, 429), statuses)
    }

    @Test
    fun `프록시를 거쳐도 화면이 아닌 출처의 요청은 막는다`() {
        val status = refresh {
            fromProxy("198.51.100.40")
            header(HttpHeaders.ORIGIN, "https://pr-1.front.example")
        }
        assertEquals(403, status)
    }

    @Test
    fun `프록시를 거친 화면의 요청은 받는다`() {
        val status = refresh {
            fromProxy("198.51.100.41")
            header(HttpHeaders.ORIGIN, "https://front.example")
        }
        assertEquals(401, status)
    }

    private fun MockHttpServletRequestDsl.fromProxy(clientIp: String) {
        with { it.apply { remoteAddr = PROXY_IP } }
        header(TrustedProxyFilter.SECRET_HEADER, SECRET)
        header(TrustedProxyFilter.CLIENT_IP_HEADER, clientIp)
    }

    private fun refresh(request: MockHttpServletRequestDsl.() -> Unit): Int =
        mockMvc.post("/api/v1/auth/refresh", dsl = request).andReturn().response.status

    private fun redirectUriOf(provider: String, request: MockHttpServletRequestDsl.() -> Unit): String {
        val location = mockMvc.get("/oauth2/authorization/$provider", dsl = request).andReturn().response.redirectedUrl
        val encoded = UriComponentsBuilder.fromUriString(location.orEmpty()).build().queryParams.getFirst("redirect_uri")
        return URLDecoder.decode(encoded.orEmpty(), Charsets.UTF_8)
    }

    companion object {
        private const val SECRET = "test-proxy-secret-at-least-32-bytes-long"
        private const val PROXY_IP = "192.0.2.1"
    }
}
