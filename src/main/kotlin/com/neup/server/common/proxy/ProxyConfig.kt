package com.neup.server.common.proxy

import com.neup.server.common.ErrorResponseWriter
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered

@Configuration
@EnableConfigurationProperties(ProxyProperties::class)
class ProxyConfig {

    // 반복 요청 제한이 실제 사용자 IP로 세도록 가장 앞에 둡니다.
    @Bean
    fun trustedProxyFilter(
        properties: ProxyProperties,
        errorResponseWriter: ErrorResponseWriter
    ): FilterRegistrationBean<TrustedProxyFilter> {
        val registration = FilterRegistrationBean(TrustedProxyFilter(properties, errorResponseWriter))
        registration.order = Ordered.HIGHEST_PRECEDENCE
        return registration
    }
}
