package com.neup.server.post

import com.neup.server.auth.userId
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/users/{userId}/posts")
class UserPostController(private val postService: PostService) {

    @GetMapping
    fun getUserPosts(
        @PathVariable userId: Long,
        @AuthenticationPrincipal jwt: Jwt?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") @Min(1) @Max(50) size: Int
    ): PostListResponse = postService.getUserPage(userId, jwt?.userId(), cursor, size)
}
