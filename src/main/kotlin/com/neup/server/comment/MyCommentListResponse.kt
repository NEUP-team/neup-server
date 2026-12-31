package com.neup.server.comment

data class MyCommentListResponse(
    val items: List<MyCommentResponse>,
    val nextCursor: String?
)
