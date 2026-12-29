package com.neup.server.reaction

import com.neup.server.post.PostAuthorResponse
import com.neup.server.sanction.ViolatedRule
import java.time.Instant

data class ReactionResponse(
    val id: Long,
    val type: ReactionType,
    val postId: Long,
    val subjectName: String,
    val author: PostAuthorResponse,
    val content: String?,
    val violatedRule: ViolatedRule?,
    val isRead: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(reaction: Reaction, violatedRule: ViolatedRule?): ReactionResponse = ReactionResponse(
            id = reaction.id,
            type = reaction.type,
            postId = reaction.post.id,
            subjectName = reaction.post.subjectName,
            author = PostAuthorResponse.from(reaction.actor),
            content = reaction.comment?.content,
            violatedRule = violatedRule,
            isRead = reaction.readAt != null,
            createdAt = reaction.createdAt
        )
    }
}
