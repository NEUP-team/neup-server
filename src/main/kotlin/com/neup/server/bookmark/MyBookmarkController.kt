package com.neup.server.bookmark

import com.neup.server.auth.userId
import com.neup.server.post.PostListResponse
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/users/me/bookmarks")
class MyBookmarkController(private val bookmarkService: BookmarkService) {

    @GetMapping
    fun getMyBookmarks(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") @Min(1) @Max(50) size: Int
    ): PostListResponse = bookmarkService.getMyPage(jwt.userId(), cursor, size)
}
