package com.neup.server.post

import com.neup.server.auth.userId
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
@RequestMapping("/api/v1/posts")
class PostController(private val postService: PostService) {

    @PostMapping
    fun createPost(
        @AuthenticationPrincipal jwt: Jwt,
        @Valid @RequestBody request: CreatePostRequest
    ): ResponseEntity<PostDetailResponse> {
        val post = postService.create(jwt.userId(), request)
        val location = URI.create("/api/v1/posts/${post.id}")
        return ResponseEntity.created(location).body(post)
    }

    @GetMapping("/{postId}")
    fun getPost(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt?
    ): PostDetailResponse = postService.getDetail(postId, jwt?.userId())
}
