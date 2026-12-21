package com.neup.server.bookmark

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "neup.bookmark")
data class BookmarkProperties(
    val maxChangesPerMinute: Int
)
