package com.neup.server.common.requestsize

import com.neup.server.common.ErrorResponseWriter
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered

@Configuration
@EnableConfigurationProperties(RequestSizeProperties::class)
class RequestSizeConfig {

    @Bean
    fun requestSizeLimitFilter(
        properties: RequestSizeProperties,
        errorResponseWriter: ErrorResponseWriter
    ): FilterRegistrationBean<RequestSizeLimitFilter> {
        val registration = FilterRegistrationBean(RequestSizeLimitFilter(properties, errorResponseWriter))
        registration.order = FILTER_ORDER
        return registration
    }

    companion object {
        // 반복 요청 제한 바로 다음에 둡니다.
        private const val FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 2
    }
}
