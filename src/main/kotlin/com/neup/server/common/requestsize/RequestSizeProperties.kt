package com.neup.server.common.requestsize

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("neup.request")
data class RequestSizeProperties(
    val maxBodyBytes: Long
)
