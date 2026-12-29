package com.neup.server.comment

import com.neup.server.moderation.AiCheckInput
import com.neup.server.moderation.CheckTarget
import com.neup.server.moderation.ContentChecker
import org.springframework.stereotype.Service

// 외부 검사를 기다리는 동안 DB 연결을 잡고 있지 않게, 확인·검사·저장을 따로 합니다.
@Service
class CommentWriteService(
    private val commentService: CommentService,
    private val contentChecker: ContentChecker
) {

    fun create(userId: Long, postId: Long, request: CreateCommentRequest): CommentResponse {
        val target = commentService.checkCanCreate(userId, postId)
        val content = request.content.trim()
        val aiCheckInput = AiCheckInput(subject = target.subjectName, reason = target.reason, comment = content)
        val checked = contentChecker.check(userId, CheckTarget.COMMENT, listOf(content), aiCheckInput)
        return commentService.create(userId, postId, request, checked)
    }
}
