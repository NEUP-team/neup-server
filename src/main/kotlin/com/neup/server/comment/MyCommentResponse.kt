package com.neup.server.comment

import com.neup.server.post.PostCategory
import java.time.Instant

data class MyCommentResponse(
    val id: Long,
    val postId: Long,
    val subjectName: String,
    val category: PostCategory,
    val content: String,
    val isHidden: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(commentWithPost: CommentWithPost): MyCommentResponse {
            val comment = commentWithPost.comment
            val post = commentWithPost.post
            return MyCommentResponse(
                id = comment.id,
                postId = post.id,
                subjectName = post.subjectName,
                category = post.category,
                content = comment.content,
                isHidden = comment.hiddenAt != null,
                createdAt = comment.createdAt
            )
        }
    }
}
