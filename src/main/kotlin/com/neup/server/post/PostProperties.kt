package com.neup.server.post

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "neup.post")
data class PostProperties(
    val maxPostsPerHour: Int,
    val maxChangesPerMinute: Int
)
