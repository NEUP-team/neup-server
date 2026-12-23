package com.neup.server.common.ratelimit

import com.neup.server.common.ErrorResponseWriter
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered

@Configuration
@EnableConfigurationProperties(RateLimitProperties::class)
class RateLimitConfig {

    // 로그인 처리를 포함한 모든 필터보다 먼저 막아야 해서 프록시 확인 바로 다음에 둡니다.
    @Bean
    fun rateLimitFilter(
        rateLimiter: RateLimiter,
        properties: RateLimitProperties,
        errorResponseWriter: ErrorResponseWriter
    ): FilterRegistrationBean<RateLimitFilter> {
        val registration = FilterRegistrationBean(RateLimitFilter(rateLimiter, properties, errorResponseWriter))
        registration.order = FILTER_ORDER
        return registration
    }

    companion object {
        private const val FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 1
    }
}
