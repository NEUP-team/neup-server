package com.neup.server.auth

import com.nimbusds.jwt.JWTClaimsSet
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.OAuth2AccessToken
import org.springframework.security.oauth2.core.OAuth2AuthorizationException
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse
import org.springframework.security.oauth2.core.oidc.OidcIdToken
import org.springframework.security.oauth2.jwt.JwtException
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.util.Date
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

// 서버가 켜질 때 한 번만 도는 설정이라, 변이 테스트가 바꾼 코드도 실행하도록 설정을 직접 만들어 확인합니다.
class OAuth2ClientConfigTest {

    private val fakeProvider = FakeLoginProvider()
    private val config = OAuth2ClientConfig(
        AuthProperties(
            frontUrl = "http://localhost:8080",
            tokenSecret = "test-token-secret-at-least-32-bytes-long",
            accessTokenValidity = Duration.ofMinutes(30),
            refreshTokenValidity = Duration.ofDays(14),
            maxRefreshTokensPerUser = 10,
            maxUsedRefreshTokensPerUser = 1000,
            cookieSecure = true,
            externalConnectTimeout = READ_TIMEOUT,
            externalReadTimeout = READ_TIMEOUT
        )
    )

    @Test
    fun `제공자가 서명한 ID 토큰에서 누구인지 읽는다`() {
        val jwt = decode(fakeProvider.sign(validClaims().build()))

        assertEquals(SUBJECT, jwt.subject)
        assertEquals(URI(ISSUER).toURL(), jwt.claims["iss"])
    }

    @Test
    fun `다른 키로 서명한 ID 토큰은 막는다`() {
        assertThrows<JwtException> { decode(fakeProvider.signWithOtherKey(validClaims().build())) }
    }

    @Test
    fun `다른 서비스에 발급했거나 만료된 ID 토큰은 막는다`() {
        val expiresAt = Date.from(Instant.now().minus(Duration.ofMinutes(5)))

        assertThrows<JwtException> { decode(fakeProvider.sign(validClaims().audience("other-service").build())) }
        assertThrows<JwtException> { decode(fakeProvider.sign(validClaims().expirationTime(expiresAt).build())) }
    }

    @Test
    fun `공개 키를 받을 때도 오래 기다리지 않는다`() {
        fakeProvider.jwkSetDelay = READ_TIMEOUT.multipliedBy(10)

        expectFasterThan(fakeProvider.jwkSetDelay) {
            assertThrows<JwtException> { decode(fakeProvider.sign(validClaims().build())) }
        }
    }

    @Test
    fun `공개 키 주소가 없으면 확인하지 않고 넘어가는 대신 실패한다`() {
        assertThrows<IllegalStateException> {
            config.idTokenDecoderFactory().createDecoder(registration(jwkSetUri = null))
        }
    }

    @Test
    fun `공개 키를 요청마다 다시 받지 않게 제공자마다 하나만 만든다`() {
        val factory = config.idTokenDecoderFactory()

        assertSame(factory.createDecoder(registration()), factory.createDecoder(registration()))
    }

    @Test
    fun `제공자가 준 ID 토큰을 받는다`() {
        fakeProvider.idToken = "id-token"

        val response = config.authorizationCodeTokenResponseClient().getTokenResponse(grantRequest())

        assertEquals("id-token", response.additionalParameters["id_token"])
    }

    @Test
    fun `제공자가 오류로 답하면 그 오류 종류로 실패한다`() {
        fakeProvider.tokenError = "invalid_grant"

        val exception = assertThrows<OAuth2AuthorizationException> {
            config.authorizationCodeTokenResponseClient().getTokenResponse(grantRequest())
        }

        assertEquals("invalid_grant", exception.error.errorCode)
    }

    @Test
    fun `제공자가 응답하지 않으면 오래 기다리지 않고 실패한다`() {
        fakeProvider.tokenDelay = READ_TIMEOUT.multipliedBy(10)

        expectFasterThan(fakeProvider.tokenDelay) {
            assertThrows<OAuth2AuthorizationException> {
                config.authorizationCodeTokenResponseClient().getTokenResponse(grantRequest())
            }
        }
    }

    @Test
    fun `사용자 정보 주소를 부르지 않고 ID 토큰의 값만 쓴다`() {
        fakeProvider.idToken = fakeProvider.sign(validClaims().build())
        val now = Instant.now()
        val idToken = OidcIdToken(fakeProvider.idToken, now, now.plusSeconds(60), mapOf("sub" to SUBJECT))
        val accessToken = OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER, "access", now, now.plusSeconds(60), setOf("openid")
        )

        val user = config.oidcUserService().loadUser(OidcUserRequest(registration(), accessToken, idToken))

        assertEquals(SUBJECT, user.subject)
        assertEquals(0, fakeProvider.userInfoRequestCount)
    }

    private fun decode(idToken: String) = config.idTokenDecoderFactory().createDecoder(registration()).decode(idToken)

    private fun expectFasterThan(limit: Duration, block: () -> Unit) {
        val startedAt = Instant.now()
        block()
        assertTrue(Duration.between(startedAt, Instant.now()) < limit)
    }

    private fun validClaims(): JWTClaimsSet.Builder {
        val now = Instant.now()
        return JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(CLIENT_ID)
            .subject(SUBJECT)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(600)))
    }

    private fun registration(jwkSetUri: String? = fakeProvider.jwkSetUri): ClientRegistration =
        ClientRegistration.withRegistrationId("google")
            .clientId(CLIENT_ID)
            .clientSecret("client-secret")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri(REDIRECT_URI)
            .scope("openid")
            .authorizationUri("http://localhost/authorize")
            .tokenUri(fakeProvider.tokenUri)
            .jwkSetUri(jwkSetUri)
            .userInfoUri(fakeProvider.userInfoUri)
            .userNameAttributeName("sub")
            .issuerUri(ISSUER)
            .build()

    private fun grantRequest(): OAuth2AuthorizationCodeGrantRequest {
        val authorizationRequest = OAuth2AuthorizationRequest.authorizationCode()
            .clientId(CLIENT_ID)
            .authorizationUri("http://localhost/authorize")
            .redirectUri(REDIRECT_URI)
            .state("state")
            .build()
        val authorizationResponse = OAuth2AuthorizationResponse.success("code")
            .redirectUri(REDIRECT_URI)
            .state("state")
            .build()
        val exchange = OAuth2AuthorizationExchange(authorizationRequest, authorizationResponse)
        return OAuth2AuthorizationCodeGrantRequest(registration(), exchange)
    }

    companion object {
        private const val CLIENT_ID = "test-client-id"
        private const val SUBJECT = "provider-user"
        private const val ISSUER = "https://accounts.google.com"
        private const val REDIRECT_URI = "http://localhost/login/oauth2/code/google"
        private val READ_TIMEOUT: Duration = Duration.ofMillis(500)
    }
}
