package com.neup.server.report

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "neup.report")
data class ReportProperties(
    val maxReportsPerMinute: Int,
    val maxReportsPerDay: Int,
    val hideThreshold: Int,
    val minReporterAge: Duration
)
