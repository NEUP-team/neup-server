package com.neup.server.consent

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "neup.consent")
data class ConsentProperties(
    val termsVersion: Int,
    val maxChangesPerMinute: Int,
    val enforced: Boolean
)
