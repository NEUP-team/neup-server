package com.neup.server.user

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "neup.nickname")
data class NicknameProperties(
    val changeInterval: Duration
)
