package com.neup.server.thanks

import com.neup.server.auth.userId
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/posts/{postId}/thanks")
class ThanksController(private val thanksService: ThanksService) {

    @PostMapping
    fun sendThanks(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt
    ): ThanksResponse = thanksService.send(jwt.userId(), postId)

    @DeleteMapping
    fun cancelThanks(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt
    ): ThanksResponse = thanksService.cancel(jwt.userId(), postId)
}
