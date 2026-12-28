package com.neup.server.common.ratelimit

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("neup.rate-limit")
data class RateLimitProperties(
    val authPerMinute: Int,
    val writePerMinute: Int,
    val readPerMinute: Int,
    val searchPerMinute: Int,
    val maxTrackedClients: Int
)
