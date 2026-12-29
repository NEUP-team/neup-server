package com.neup.server.post

import com.neup.server.moderation.BashingInput
import com.neup.server.moderation.CheckTarget
import com.neup.server.moderation.CheckedContent
import com.neup.server.moderation.ContentChecker
import org.springframework.stereotype.Service

// 외부 검사를 기다리는 동안 DB 연결과 글 줄을 잡고 있지 않게, 확인·검사·저장을 따로 합니다.
@Service
class PostWriteService(
    private val postService: PostService,
    private val contentChecker: ContentChecker
) {

    fun create(userId: Long, request: PostRequest): PostDetailResponse {
        postService.checkCanCreate(userId)
        val checked = contentChecker.check(userId, CheckTarget.POST, textsOf(request), bashingInputOf(request))
        return postService.create(userId, request, checked)
    }

    fun edit(userId: Long, postId: Long, request: PostRequest): PostDetailResponse {
        val currentTexts = postService.findTextsToEdit(userId, postId)
        val newTexts = textsOf(request)
        // 종류나 주소만 바꾼 글까지 다시 검사하면 한도와 비용만 쓰므로 건너뜁니다.
        val checked = if (newTexts == currentTexts) {
            CheckedContent.CLEAN
        } else {
            contentChecker.check(userId, CheckTarget.POST, newTexts, bashingInputOf(request))
        }
        return postService.edit(userId, postId, request, checked)
    }

    private fun textsOf(request: PostRequest): List<String> =
        PostTexts.of(request.subjectName, request.reason, request.nextStep, request.guides.map { it.title })

    private fun bashingInputOf(request: PostRequest): BashingInput =
        BashingInput(
            subject = request.subjectName.trim(),
            reason = request.reason.trim(),
            nextStep = request.nextStep?.trim(),
            guides = request.guides.map { it.title.trim() }
        )
}
