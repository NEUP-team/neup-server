package com.neup.server.auth

import com.neup.server.user.AuthProvider
import com.neup.server.user.SocialAccount
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

// 소셜 로그인은 마쳤지만 약관에 동의하지 않은 사람입니다. 동의하지 않고 나가면 서버에 아무것도 남지 않게 DB가 아니라 서명한 값에 담습니다.
// 액세스 토큰과 다른 키로 서명해, 이 값을 로그인한 사람의 토큰으로 쓰지 못하게 합니다.
@Component
class SignupTicketProvider(properties: AuthProperties, private val clock: Clock) {

    private val signingKey = TokenKeys.derive(properties.tokenSecret, KEY_PURPOSE)
    private val encoder: JwtEncoder = NimbusJwtEncoder.withSecretKey(signingKey).build()
    private val decoder: JwtDecoder = createDecoder()

    fun issue(account: SocialAccount): String {
        val now = clock.instant()
        val claims = JwtClaimsSet.builder()
            .issuer(JwtConfig.ISSUER)
            .subject(account.providerUserId)
            .claim(PROVIDER_CLAIM, account.provider.name)
            .issuedAt(now)
            .expiresAt(now.plus(VALIDITY))
            .build()
        val header = JwsHeader.with(MacAlgorithm.HS256).build()
        return encoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue
    }

    // 위조했거나 만료된 값이면 null입니다.
    fun read(ticket: String): SocialAccount? {
        val jwt = try {
            decoder.decode(ticket)
        } catch (_: JwtException) {
            return null
        }
        val provider = jwt.getClaimAsString(PROVIDER_CLAIM) ?: return null
        val providerUserId = jwt.subject ?: return null
        return SocialAccount(AuthProvider.valueOf(provider), providerUserId)
    }

    private fun createDecoder(): JwtDecoder {
        val decoder = NimbusJwtDecoder.withSecretKey(signingKey).macAlgorithm(MacAlgorithm.HS256).build()
        val timestampValidator = JwtTimestampValidator(Duration.ZERO)
        timestampValidator.setClock(clock)
        decoder.setJwtValidator(DelegatingOAuth2TokenValidator(timestampValidator, JwtIssuerValidator(JwtConfig.ISSUER)))
        return decoder
    }

    companion object {
        private const val KEY_PURPOSE = "signup-ticket"
        private const val PROVIDER_CLAIM = "provider"
        private val VALIDITY: Duration = Duration.ofMinutes(10)
    }
}
