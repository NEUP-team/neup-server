package com.neup.server.post

data class PostListResponse(
    val items: List<PostResponse>,
    val nextCursor: String?
)
