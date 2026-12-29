package com.neup.server.auth

import com.neup.server.common.ErrorResponseWriter
import com.neup.server.common.ratelimit.AccountRateLimitFilter
import com.neup.server.common.ratelimit.RateLimitGuard
import com.neup.server.consent.ConsentFilter
import com.neup.server.consent.ConsentService
import com.neup.server.sanction.BannedUserFilter
import com.neup.server.sanction.SanctionService
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.AuthorizationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

@Configuration
@EnableConfigurationProperties(AuthProperties::class)
class SecurityConfig(private val properties: AuthProperties) {

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        authorizationRequestRepository: CookieOAuth2AuthorizationRequestRepository,
        accessTokenResponseClient: OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest>,
        successHandler: OAuth2LoginSuccessHandler,
        failureHandler: OAuth2LoginFailureHandler,
        entryPoint: ApiAuthenticationEntryPoint,
        rateLimitGuard: RateLimitGuard,
        sanctionService: SanctionService,
        consentService: ConsentService,
        errorResponseWriter: ErrorResponseWriter
    ): SecurityFilterChain {
        http
            // 토큰을 헤더로 받고, 리프레시 쿠키는 SameSite=Lax·경로 제한으로 다른 사이트의 요청에 실리지 않게 합니다.
            .csrf { it.disable() }
            .cors { }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .logout { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .oauth2Login { login ->
                login.authorizationEndpoint { it.authorizationRequestRepository(authorizationRequestRepository) }
                login.tokenEndpoint { it.accessTokenResponseClient(accessTokenResponseClient) }
                login.successHandler(successHandler)
                login.failureHandler(failureHandler)
            }
            .oauth2ResourceServer {
                it.jwt { }
                it.authenticationEntryPoint(entryPoint)
                it.accessDeniedHandler(entryPoint)
            }
            .exceptionHandling {
                it.authenticationEntryPoint(entryPoint)
                it.accessDeniedHandler(entryPoint)
            }
            .addFilterBefore(AccountRateLimitFilter(rateLimitGuard), AuthorizationFilter::class.java)
            .addFilterAfter(BannedUserFilter(sanctionService, errorResponseWriter), AccountRateLimitFilter::class.java)
            .addFilterAfter(ConsentFilter(consentService, errorResponseWriter), BannedUserFilter::class.java)
            .authorizeHttpRequests {
                it.requestMatchers("/error").permitAll()
                it.requestMatchers("/api/v1/auth/**").permitAll()
                it.requestMatchers("/api/v1/users/me", "/api/v1/users/me/**").authenticated()
                it.requestMatchers(HttpMethod.GET, "/api/**").permitAll()
                it.requestMatchers(HttpMethod.HEAD, "/api/**").permitAll()
                it.requestMatchers("/api/**").authenticated()
                // 정해 두지 않은 주소는 실수로 열리지 않게 모두 막습니다.
                it.anyRequest().denyAll()
            }
        return http.build()
    }

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val configuration = CorsConfiguration()
        configuration.allowedOrigins = listOf(properties.frontUrl)
        configuration.allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE")
        configuration.allowedHeaders = listOf("Authorization", "Content-Type")
        configuration.allowCredentials = true
        val source = UrlBasedCorsConfigurationSource()
        source.registerCorsConfiguration("/api/**", configuration)
        return source
    }
}
