package com.neup.server.reaction

import com.neup.server.post.PostAuthorResponse
import java.time.Instant

data class ReactionResponse(
    val id: Long,
    val type: ReactionType,
    val postId: Long,
    val subjectName: String,
    val author: PostAuthorResponse,
    val content: String?,
    val isRead: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(reaction: Reaction): ReactionResponse = ReactionResponse(
            id = reaction.id,
            type = reaction.type,
            postId = reaction.post.id,
            subjectName = reaction.post.subjectName,
            author = PostAuthorResponse.from(reaction.actor),
            content = reaction.comment?.content,
            isRead = reaction.readAt != null,
            createdAt = reaction.createdAt
        )
    }
}
