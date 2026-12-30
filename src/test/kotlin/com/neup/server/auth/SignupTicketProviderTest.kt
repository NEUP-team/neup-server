package com.neup.server.auth

import com.neup.server.user.AuthProvider
import com.neup.server.user.SocialAccount
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.JwtException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SignupTicketProviderTest {

    private val now = Instant.parse("2026-12-30T06:00:00Z")
    private val provider = providerAt(now)
    private val ticket = provider.issue(ACCOUNT)

    @Test
    fun `준 값에서 제공자와 고유 ID를 다시 읽는다`() {
        AuthProvider.entries.forEach {
            val account = SocialAccount(it, "social-id")
            assertEquals(account, provider.read(provider.issue(account)))
        }
    }

    @Test
    fun `10분이 지나면 읽지 않는다`() {
        assertEquals(ACCOUNT, providerAt(now.plus(Duration.ofMinutes(10)).minusSeconds(1)).read(ticket))
        assertNull(providerAt(now.plus(Duration.ofMinutes(10)).plusSeconds(1)).read(ticket))
    }

    @Test
    fun `내용을 바꾸거나 다른 비밀 값으로 만들었거나 형식이 다르면 읽지 않는다`() {
        val (header, _, signature) = ticket.split(".")
        val otherPayload = provider.issue(SocialAccount(AuthProvider.GOOGLE, "other-id")).split(".")[1]
        val noneHeader = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"none"}""".toByteArray())
        val otherSecretTicket = SignupTicketProvider(properties("another-secret-at-least-32-bytes-long"), clockAt(now))
            .issue(ACCOUNT)

        listOf(
            "$header.$otherPayload.$signature",
            "$noneHeader.$otherPayload.",
            otherSecretTicket,
            "not-a-ticket",
            ""
        ).forEach { assertNull(provider.read(it), it) }
    }

    @Test
    fun `액세스 토큰과 서로 바꿔 쓸 수 없다`() {
        val jwtConfig = JwtConfig(properties())
        val accessToken = AccessTokenProvider(jwtConfig.jwtEncoder(), properties(), clockAt(now)).issue(1).value

        assertNull(provider.read(accessToken))
        assertFailsWith<JwtException> { jwtConfig.jwtDecoder(clockAt(now)).decode(ticket) }
    }

    private fun providerAt(instant: Instant) = SignupTicketProvider(properties(), clockAt(instant))

    private fun clockAt(instant: Instant): Clock = Clock.fixed(instant, ZoneOffset.UTC)

    private fun properties(tokenSecret: String = "test-token-secret-at-least-32-bytes-long") = AuthProperties(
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
        private val ACCOUNT = SocialAccount(AuthProvider.KAKAO, "social-id")
    }
}
