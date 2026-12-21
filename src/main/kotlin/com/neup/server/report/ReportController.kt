package com.neup.server.report

import com.neup.server.auth.userId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/posts/{postId}")
class ReportController(private val reportService: ReportService) {

    @PostMapping("/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun reportPost(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt,
        @Valid @RequestBody request: ReportRequest
    ) {
        reportService.reportPost(jwt.userId(), postId, request)
    }

    @PostMapping("/comments/{commentId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun reportComment(
        @PathVariable postId: Long,
        @PathVariable commentId: Long,
        @AuthenticationPrincipal jwt: Jwt,
        @Valid @RequestBody request: ReportRequest
    ) {
        reportService.reportComment(jwt.userId(), postId, commentId, request)
    }
}
