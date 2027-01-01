package com.neup.server.comment

import com.neup.server.auth.userId
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/posts/{postId}/comments")
class CommentController(
    private val commentService: CommentService,
    private val commentWriteService: CommentWriteService
) {

    @GetMapping
    fun getComments(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") @Min(1) @Max(50) size: Int
    ): CommentListResponse = commentService.getPage(postId, jwt?.userId(), cursor, size)

    @GetMapping("/{commentId}")
    fun getComment(
        @PathVariable postId: Long,
        @PathVariable commentId: Long,
        @AuthenticationPrincipal jwt: Jwt?
    ): CommentResponse = commentService.get(postId, commentId, jwt?.userId())

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun createComment(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt,
        @Valid @RequestBody request: CreateCommentRequest
    ): CommentResponse = commentWriteService.create(jwt.userId(), postId, request)

    @DeleteMapping("/{commentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteComment(
        @PathVariable postId: Long,
        @PathVariable commentId: Long,
        @AuthenticationPrincipal jwt: Jwt
    ) {
        commentService.delete(jwt.userId(), postId, commentId)
    }
}
