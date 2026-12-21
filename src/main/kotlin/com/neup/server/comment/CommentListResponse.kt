package com.neup.server.comment

data class CommentListResponse(
    val items: List<CommentResponse>,
    val nextCursor: String?
)
