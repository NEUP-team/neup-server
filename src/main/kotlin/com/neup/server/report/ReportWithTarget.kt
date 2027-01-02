package com.neup.server.report

import com.neup.server.comment.Comment
import com.neup.server.post.Post

data class ReportWithTarget(
    val report: Report,
    val post: Post,
    val isPostWithdrawn: Boolean,
    val visibleComment: Comment?
)
