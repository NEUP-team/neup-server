package com.neup.server.reaction

import com.neup.server.auth.userId
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/users/me/reactions")
class ReactionController(private val reactionService: ReactionService) {

    @GetMapping
    fun getReactions(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") @Min(1) @Max(50) size: Int
    ): ReactionListResponse = reactionService.getPage(jwt.userId(), cursor, size)

    @GetMapping("/unseen-count")
    fun getUnseenCount(@AuthenticationPrincipal jwt: Jwt): UnseenReactionCountResponse =
        reactionService.getUnseenCount(jwt.userId())

    @PostMapping("/seen")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun markSeen(@AuthenticationPrincipal jwt: Jwt) {
        reactionService.markSeen(jwt.userId())
    }

    @PostMapping("/{reactionId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun markRead(
        @PathVariable reactionId: Long,
        @AuthenticationPrincipal jwt: Jwt
    ) {
        reactionService.markRead(jwt.userId(), reactionId)
    }
}
