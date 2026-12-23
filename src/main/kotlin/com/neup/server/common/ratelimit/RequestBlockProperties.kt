package com.neup.server.common.ratelimit

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("neup.request-block")
data class RequestBlockProperties(
    val rejectionThreshold: Int,
    val rejectionWindow: Duration,
    val blockDuration: Duration,
    val refreshInterval: Duration,
    val maxLoadedBlocks: Int,
    val expiredRetention: Duration
)
