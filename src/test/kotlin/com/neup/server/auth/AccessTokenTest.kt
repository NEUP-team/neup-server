package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.time.Instant
import java.util.Base64

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class AccessTokenTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val accessTokenProvider: AccessTokenProvider
) {

    @Test
    fun `다른 키로 서명한 토큰은 401로 막는다`() {
        val forged = encode("other-token-secret-at-least-32-bytes-long", issuer = JwtConfig.ISSUER, expiresAt = Instant.now().plusSeconds(600))
        expectUnauthorized(forged)
    }

    @Test
    fun `만료된 토큰은 401로 막는다`() {
        val expired = encode(TEST_SECRET, issuer = JwtConfig.ISSUER, expiresAt = Instant.now().minusSeconds(1))
        expectUnauthorized(expired)
    }

    @Test
    fun `다른 발급자의 토큰은 401로 막는다`() {
        val otherIssuer = encode(TEST_SECRET, issuer = "someone-else", expiresAt = Instant.now().plusSeconds(600))
        expectUnauthorized(otherIssuer)
    }

    @Test
    fun `내용을 바꾼 토큰은 401로 막는다`() {
        val token = accessTokenProvider.issue(1).value
        val parts = token.split(".")
        val forgedPayload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"iss":"neup","sub":"2","exp":9999999999}""".toByteArray())
        expectUnauthorized("${parts[0]}.$forgedPayload.${parts[2]}")
    }

    @Test
    fun `서명 없는 alg none 토큰은 401로 막는다`() {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"none"}""".toByteArray())
        val payload = encoder.encodeToString("""{"iss":"neup","sub":"1","exp":9999999999}""".toByteArray())
        expectUnauthorized("$header.$payload.")
    }

    // 운영 키를 알 수 없으니 같은 방식으로 용도별 키를 만들어 서명합니다.
    private fun encode(secret: String, issuer: String, expiresAt: Instant): String {
        val encoder = NimbusJwtEncoder.withSecretKey(TokenKeys.derive(secret, "access-token")).build()
        val claims = JwtClaimsSet.builder()
            .issuer(issuer)
            .subject("1")
            .issuedAt(expiresAt.minusSeconds(1800))
            .expiresAt(expiresAt)
            .build()
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).tokenValue
    }

    private fun expectUnauthorized(token: String) {
        mockMvc.post("/api/v1/unknown") { header(HttpHeaders.AUTHORIZATION, "Bearer $token") }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    companion object {
        private const val TEST_SECRET = "test-token-secret-at-least-32-bytes-long"
    }
}
