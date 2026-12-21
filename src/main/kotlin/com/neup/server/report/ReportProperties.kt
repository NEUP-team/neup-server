package com.neup.server.report

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "neup.report")
data class ReportProperties(
    val maxReportsPerMinute: Int,
    val maxReportsPerDay: Int
)
