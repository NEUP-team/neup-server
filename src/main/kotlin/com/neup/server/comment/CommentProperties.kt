package com.neup.server.comment

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "neup.comment")
data class CommentProperties(
    val maxCommentsPerHour: Int,
    val maxChangesPerMinute: Int
)
