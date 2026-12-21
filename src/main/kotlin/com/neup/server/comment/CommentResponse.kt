package com.neup.server.comment

import com.neup.server.post.PostAuthorResponse
import java.time.Instant

data class CommentResponse(
    val id: Long,
    val author: PostAuthorResponse,
    val content: String,
    val isPostAuthor: Boolean,
    val hasSentThanks: Boolean,
    val isMine: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(comment: Comment, postAuthorId: Long, hasSentThanks: Boolean, viewerId: Long?): CommentResponse {
            val authorId = comment.author.id
            return CommentResponse(
                id = comment.id,
                author = PostAuthorResponse.from(comment.author),
                content = comment.content,
                isPostAuthor = authorId == postAuthorId,
                hasSentThanks = hasSentThanks,
                isMine = authorId == viewerId,
                createdAt = comment.createdAt
            )
        }
    }
}
