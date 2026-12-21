package com.neup.server.thanks

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "neup.thanks")
data class ThanksProperties(
    val maxChangesPerMinute: Int
)
