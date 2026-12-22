package com.neup.server.post

data class PostPageResponse(
    val items: List<PostResponse>,
    val page: Int,
    val totalPages: Int,
    val totalCount: Long
)
