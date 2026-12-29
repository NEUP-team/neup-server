package com.neup.server.post

data class CommentTarget(
    val authorId: Long,
    val subjectName: String,
    val reason: String
)
