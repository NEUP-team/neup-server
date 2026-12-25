package com.neup.server.common.errorreport

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration

@Configuration
@EnableConfigurationProperties(ErrorReportProperties::class)
class ErrorReportConfig
