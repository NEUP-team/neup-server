package com.neup.server.common.errorreport

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("neup.error-report")
data class ErrorReportProperties(
    val dsn: String,
    val environment: String,
    val release: String,
    val maxSameErrorsPerDay: Int,
    val maxErrorsPerDay: Int
)
