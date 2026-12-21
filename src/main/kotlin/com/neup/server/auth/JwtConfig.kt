package com.neup.server.auth

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import java.time.Clock
import java.time.Duration

@Configuration
class JwtConfig(private val properties: AuthProperties) {

    private val signingKey = TokenKeys.derive(properties.tokenSecret, KEY_PURPOSE)

    @Bean
    fun jwtEncoder(): JwtEncoder = NimbusJwtEncoder.withSecretKey(signingKey).build()

    @Bean
    fun jwtDecoder(clock: Clock): JwtDecoder {
        // HS256 한 가지만 받아, 알고리즘을 바꿔(none 등) 서명 검사를 피하는 토큰을 막습니다.
        val decoder = NimbusJwtDecoder.withSecretKey(signingKey).macAlgorithm(MacAlgorithm.HS256).build()
        val timestampValidator = JwtTimestampValidator(Duration.ZERO)
        timestampValidator.setClock(clock)
        decoder.setJwtValidator(DelegatingOAuth2TokenValidator(timestampValidator, JwtIssuerValidator(ISSUER)))
        return decoder
    }

    companion object {
        const val ISSUER = "neup"
        private const val KEY_PURPOSE = "access-token"
    }
}
