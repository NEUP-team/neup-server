package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.nimbusds.jwt.JWTClaimsSet
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.web.util.UriComponentsBuilder
import java.net.URLDecoder
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// 로그인 시작부터 콜백까지 실제 설정 그대로 지나가며, 가짜 제공자가 준 ID 토큰을 걸러 내는지 봅니다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class IdTokenVerificationTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userRepository: UserRepository
) {

    private val providerUserId = UUID.randomUUID().toString()

    @BeforeEach
    fun resetDelay() {
        fakeProvider.tokenDelay = Duration.ZERO
        fakeProvider.userInfoDelay = Duration.ZERO
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `제공자가 서명한 ID 토큰이면 그 사람으로 로그인한다`(provider: AuthProvider) {
        val response = login(provider) { fakeProvider.sign(it.build()) }

        assertEquals(CALLBACK_URL, response.redirectedUrl)
        assertTrue(response.getHeaders(HttpHeaders.SET_COOKIE).any { it.startsWith("refresh_token=") })
        assertNotNull(userRepository.findByProviderAndProviderUserId(provider, providerUserId))
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `다른 키로 서명한 ID 토큰은 막는다`(provider: AuthProvider) {
        expectRejected(provider) { fakeProvider.signWithOtherKey(it.build()) }
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `서명이 없는 ID 토큰은 막는다`(provider: AuthProvider) {
        expectRejected(provider) { fakeProvider.withoutSignature(it.build()) }
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `공개 키를 비밀 키처럼 써서 서명한 ID 토큰은 막는다`(provider: AuthProvider) {
        expectRejected(provider) { fakeProvider.signWithPublicKeyAsSecret(it.build()) }
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `다른 서비스에 발급한 ID 토큰은 막는다`(provider: AuthProvider) {
        expectRejected(provider) { fakeProvider.sign(it.audience("other-service").build()) }
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `만료된 ID 토큰은 막는다`(provider: AuthProvider) {
        val expiresAt = Date.from(Instant.now().minus(Duration.ofMinutes(5)))
        expectRejected(provider) { fakeProvider.sign(it.expirationTime(expiresAt).build()) }
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `다른 로그인 요청에 발급한 ID 토큰은 막는다`(provider: AuthProvider) {
        expectRejected(provider) { fakeProvider.sign(it.claim("nonce", "other-request").build()) }
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `누구인지 적히지 않은 ID 토큰은 막는다`(provider: AuthProvider) {
        expectRejected(provider) { fakeProvider.sign(it.subject(null).build()) }
    }

    @Test
    fun `구글이 아닌 곳이 발급한 ID 토큰은 구글 로그인에서 막는다`() {
        expectRejected(AuthProvider.GOOGLE) { fakeProvider.sign(it.issuer("https://evil.example").build()) }
    }

    @Test
    fun `제공자가 응답하지 않으면 기다리지 않고 실패로 돌려보낸다`() {
        fakeProvider.tokenDelay = READ_TIMEOUT.multipliedBy(10)
        val startedAt = Instant.now()

        expectRejected(AuthProvider.KAKAO) { fakeProvider.sign(it.build()) }

        assertTrue(Duration.between(startedAt, Instant.now()) < fakeProvider.tokenDelay)
    }

    @ParameterizedTest
    @EnumSource(AuthProvider::class)
    fun `제공자의 사용자 정보 주소가 응답하지 않아도 로그인을 붙잡지 않는다`(provider: AuthProvider) {
        fakeProvider.userInfoDelay = READ_TIMEOUT.multipliedBy(10)
        val startedAt = Instant.now()

        val response = login(provider) { fakeProvider.sign(it.build()) }

        assertEquals(CALLBACK_URL, response.redirectedUrl)
        assertTrue(Duration.between(startedAt, Instant.now()) < fakeProvider.userInfoDelay)
    }

    private fun expectRejected(provider: AuthProvider, issue: (JWTClaimsSet.Builder) -> String) {
        val response = login(provider, issue)

        assertEquals("$CALLBACK_URL?error=LOGIN_FAILED", response.redirectedUrl)
        assertTrue(response.getHeaders(HttpHeaders.SET_COOKIE).none { it.startsWith("refresh_token=") })
        assertNull(userRepository.findByProviderAndProviderUserId(provider, providerUserId))
    }

    private fun login(provider: AuthProvider, issue: (JWTClaimsSet.Builder) -> String): MockHttpServletResponse {
        val registrationId = provider.name.lowercase()
        val started = mockMvc.get("/oauth2/authorization/$registrationId").andReturn().response
        val location = assertNotNull(started.redirectedUrl)
        val query = UriComponentsBuilder.fromUriString(location).build().queryParams
        val state = URLDecoder.decode(assertNotNull(query.getFirst("state")), Charsets.UTF_8)
        val requestCookie = assertNotNull(started.getHeader(HttpHeaders.SET_COOKIE)).substringBefore(";")
        fakeProvider.idToken = issue(validClaims(provider, assertNotNull(query.getFirst("nonce"))))
        return mockMvc.get("/login/oauth2/code/$registrationId") {
            param("code", "code")
            param("state", state)
            cookie(Cookie(requestCookie.substringBefore("="), requestCookie.substringAfter("=")))
        }.andReturn().response
    }

    private fun validClaims(provider: AuthProvider, nonce: String): JWTClaimsSet.Builder {
        val now = Instant.now()
        return JWTClaimsSet.Builder()
            .issuer(ISSUERS.getValue(provider))
            .audience("test-${provider.name.lowercase()}-client-id")
            .subject(providerUserId)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(600)))
            .claim("nonce", nonce)
    }

    companion object {
        private const val CALLBACK_URL = "http://localhost:8080/login/callback"
        private val READ_TIMEOUT: Duration = Duration.ofMillis(500)
        private val ISSUERS = mapOf(
            AuthProvider.GOOGLE to "https://accounts.google.com",
            AuthProvider.KAKAO to "https://kauth.kakao.com"
        )
        private val fakeProvider = FakeLoginProvider()

        @JvmStatic
        @DynamicPropertySource
        fun useFakeProvider(registry: DynamicPropertyRegistry) {
            for (provider in listOf("google", "kakao")) {
                val prefix = "spring.security.oauth2.client.provider.$provider"
                registry.add("$prefix.token-uri") { fakeProvider.tokenUri }
                registry.add("$prefix.jwk-set-uri") { fakeProvider.jwkSetUri }
            }
            registry.add("spring.security.oauth2.client.provider.google.user-info-uri") { fakeProvider.userInfoUri }
            registry.add("neup.auth.external-read-timeout") { READ_TIMEOUT }
        }
    }
}
