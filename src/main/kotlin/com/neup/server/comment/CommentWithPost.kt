package com.neup.server.comment

import com.neup.server.post.Post

data class CommentWithPost(
    val comment: Comment,
    val post: Post
)
