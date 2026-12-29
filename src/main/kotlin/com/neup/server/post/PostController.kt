package com.neup.server.post

import com.neup.server.auth.userId
import com.neup.server.common.validation.TextPatterns
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
@RequestMapping("/api/v1/posts")
class PostController(
    private val postService: PostService,
    private val postWriteService: PostWriteService
) {

    @PostMapping
    fun createPost(
        @AuthenticationPrincipal jwt: Jwt,
        @Valid @RequestBody request: PostRequest
    ): ResponseEntity<PostDetailResponse> {
        val post = postWriteService.create(jwt.userId(), request)
        val location = URI.create("/api/v1/posts/${post.id}")
        return ResponseEntity.created(location).body(post)
    }

    @GetMapping
    fun getPosts(
        @RequestParam(required = false) category: PostCategory?,
        @RequestParam(required = false) @Size(max = MAX_HOOK_FILTERS) hook: List<PostHook?>?,
        @RequestParam(required = false) @Size(max = 30) @Pattern(regexp = TextPatterns.SINGLE_LINE) keyword: String?,
        @AuthenticationPrincipal jwt: Jwt?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(50) size: Int
    ): PostPageResponse {
        val viewerId = jwt?.userId()
        // 빈 값(hook=)은 null로 들어오고, 고르지 않은 것으로 봅니다.
        val hooks = hook.orEmpty().filterNotNull().toSet()
        if (keyword == null) return postService.getPage(category, hooks, viewerId, page, size)
        return postService.search(keyword, category, hooks, viewerId, page, size)
    }

    @GetMapping("/{postId}")
    fun getPost(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt?
    ): PostDetailResponse = postService.getDetail(postId, jwt?.userId())

    @GetMapping("/{postId}/related-posts")
    fun getRelatedPosts(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") @Min(1) @Max(50) size: Int
    ): PostListResponse = postService.getRelatedPage(postId, jwt?.userId(), cursor, size)

    @PutMapping("/{postId}")
    fun editPost(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable postId: Long,
        @Valid @RequestBody request: PostRequest
    ): PostDetailResponse = postWriteService.edit(jwt.userId(), postId, request)

    @DeleteMapping("/{postId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deletePost(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable postId: Long
    ) {
        postService.delete(jwt.userId(), postId)
    }

    companion object {
        // 빠지는 포인트의 종류 수입니다. 모두 골라도 되지만 그보다 많이 보낼 일은 없습니다.
        private const val MAX_HOOK_FILTERS = 8
    }
}
