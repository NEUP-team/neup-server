package com.neup.server.reaction

data class ReactionListResponse(
    val items: List<ReactionResponse>,
    val nextCursor: String?
)
