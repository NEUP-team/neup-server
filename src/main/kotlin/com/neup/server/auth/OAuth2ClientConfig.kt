package com.neup.server.auth

import com.nimbusds.jose.jwk.source.JWKSourceBuilder
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jose.util.DefaultResourceRetriever
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.http.converter.FormHttpMessageConverter
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtDecoderFactory
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.web.client.RestClient
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

// 카카오·구글이 느리거나 응답하지 않을 때 요청 스레드가 묶이지 않도록 모든 외부 호출에 타임아웃을 둡니다.
@Configuration
class OAuth2ClientConfig(private val properties: AuthProperties) {

    @Bean
    fun authorizationCodeTokenResponseClient(): OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> {
        val errorHandler = OAuth2ErrorResponseErrorHandler()
        val restClient = RestClient.builder()
            .requestFactory(requestFactory())
            .configureMessageConverters {
                it.withFormConverter(FormHttpMessageConverter())
                it.addCustomConverter(OAuth2AccessTokenResponseHttpMessageConverter())
            }
            .defaultStatusHandler({ it.isError }) { request, response ->
                errorHandler.handleError(request.uri, request.method, response)
            }
            .build()
        val client = RestClientAuthorizationCodeTokenResponseClient()
        client.setRestClient(restClient)
        return client
    }

    @Bean
    fun idTokenDecoderFactory(): JwtDecoderFactory<ClientRegistration> {
        val decoders = ConcurrentHashMap<String, JwtDecoder>()
        return JwtDecoderFactory { registration ->
            decoders.computeIfAbsent(registration.registrationId) { createIdTokenDecoder(registration) }
        }
    }

    // 사용자를 구분하는 값은 검증한 ID 토큰에 있습니다. 제공자의 사용자 정보 주소를 부르면 타임아웃 없이 기다리게 되므로 부르지 않습니다.
    @Bean
    fun oidcUserService(): OidcUserService {
        val userService = OidcUserService()
        userService.setRetrieveUserInfo { false }
        return userService
    }

    private fun createIdTokenDecoder(registration: ClientRegistration): JwtDecoder {
        val jwkSetUri = registration.providerDetails.jwkSetUri
            ?: throw IllegalStateException("${registration.registrationId} 로그인에 jwk-set-uri가 없습니다.")
        val retriever = DefaultResourceRetriever(
            properties.externalConnectTimeout.toMillis().toInt(),
            properties.externalReadTimeout.toMillis().toInt(),
            JWK_SET_SIZE_LIMIT_BYTES
        )
        val jwkSource = JWKSourceBuilder.create<SecurityContext>(URI.create(jwkSetUri).toURL(), retriever).build()
        val decoder = NimbusJwtDecoder.withJwkSource(jwkSource)
            .jwsAlgorithm(SignatureAlgorithm.RS256)
            .build()
        decoder.setJwtValidator(DelegatingOAuth2TokenValidator(JwtTimestampValidator(), OidcIdTokenValidator(registration)))
        decoder.setClaimSetConverter(OidcIdTokenDecoderFactory.createDefaultClaimTypeConverter())
        return decoder
    }

    private fun requestFactory(): SimpleClientHttpRequestFactory {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(properties.externalConnectTimeout)
        factory.setReadTimeout(properties.externalReadTimeout)
        return factory
    }

    companion object {
        private const val JWK_SET_SIZE_LIMIT_BYTES = 51_200
    }
}
