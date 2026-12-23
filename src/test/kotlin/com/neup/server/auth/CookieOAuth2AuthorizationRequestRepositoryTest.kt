package com.neup.server.auth

import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CookieOAuth2AuthorizationRequestRepositoryTest {

    private val now = Instant.parse("2026-12-21T15:00:00Z")
    private val repository = repositoryAt(now)

    @Test
    fun `저장한 로그인 요청을 쿠키에서 다시 읽는다`() {
        val cookieValue = save(repository, authorizationRequest())

        val loaded = repository.loadAuthorizationRequest(requestWith(cookieValue))

        assertNotNull(loaded)
        assertEquals("state-value", loaded.state)
        assertEquals(setOf("openid"), loaded.scopes)
    }

    @Test
    fun `쿠키는 브라우저 한도 4KB 안에 들어간다`() {
        val cookieValue = save(repository, authorizationRequest())

        assertTrue(cookieValue.length < 4000)
    }

    @Test
    fun `값을 바꾼 쿠키는 읽지 않는다`() {
        val cookieValue = save(repository, authorizationRequest())
        val tampered = cookieValue.dropLast(2) + if (cookieValue.endsWith("AA")) "BB" else "AA"

        assertNull(repository.loadAuthorizationRequest(requestWith(tampered)))
    }

    @Test
    fun `다른 서명 키로 만든 쿠키는 읽지 않는다`() {
        val otherKeyRepository = CookieOAuth2AuthorizationRequestRepository(
            properties("another-token-secret-at-least-32-bytes"),
            Clock.fixed(now, ZoneOffset.UTC)
        )
        val cookieValue = save(otherKeyRepository, authorizationRequest())

        assertNull(repository.loadAuthorizationRequest(requestWith(cookieValue)))
    }

    @Test
    fun `5분이 지난 쿠키는 읽지 않는다`() {
        val cookieValue = save(repository, authorizationRequest())
        val later = repositoryAt(now.plus(Duration.ofMinutes(6)))

        assertNull(later.loadAuthorizationRequest(requestWith(cookieValue)))
    }

    @Test
    fun `알 수 없는 값은 읽지 않는다`() {
        assertNull(repository.loadAuthorizationRequest(requestWith("not-base64-%%%")))
        assertNull(repository.loadAuthorizationRequest(requestWith("AAAA")))
    }

    @Test
    fun `읽은 뒤 지우면 쿠키를 비운다`() {
        val cookieValue = save(repository, authorizationRequest())
        val response = MockHttpServletResponse()

        val removed = repository.removeAuthorizationRequest(requestWith(cookieValue), response)

        assertNotNull(removed)
        assertTrue(response.getHeader(HttpHeaders.SET_COOKIE).orEmpty().contains("Max-Age=0"))
    }

    private fun save(target: CookieOAuth2AuthorizationRequestRepository, request: OAuth2AuthorizationRequest): String {
        val response = MockHttpServletResponse()
        target.saveAuthorizationRequest(request, MockHttpServletRequest(), response)
        return response.getHeader(HttpHeaders.SET_COOKIE).orEmpty()
            .substringAfter("${CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME}=")
            .substringBefore(";")
    }

    private fun requestWith(cookieValue: String): MockHttpServletRequest {
        val request = MockHttpServletRequest()
        request.setCookies(Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, cookieValue))
        return request
    }

    private fun authorizationRequest(): OAuth2AuthorizationRequest =
        OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
            .clientId("test-google-client-id")
            .redirectUri("http://localhost:8081/login/oauth2/code/google")
            .scopes(setOf("openid"))
            .state("state-value")
            .attributes { it["registration_id"] = "google" }
            .additionalParameters { it["nonce"] = "hashed-nonce-value-hashed-nonce-value-1234" }
            .build()

    private fun repositoryAt(instant: Instant) =
        CookieOAuth2AuthorizationRequestRepository(properties(TOKEN_SECRET), Clock.fixed(instant, ZoneOffset.UTC))

    private fun properties(tokenSecret: String) = AuthProperties(
        frontUrl = "http://localhost:8080",
        tokenSecret = tokenSecret,
        accessTokenValidity = Duration.ofMinutes(30),
        refreshTokenValidity = Duration.ofDays(14),
        maxRefreshTokensPerUser = 10,
        maxUsedRefreshTokensPerUser = 1000,
        cookieSecure = true,
        externalConnectTimeout = Duration.ofSeconds(3),
        externalReadTimeout = Duration.ofSeconds(5)
    )

    companion object {
        private const val TOKEN_SECRET = "test-token-secret-at-least-32-bytes-long"
    }
}
