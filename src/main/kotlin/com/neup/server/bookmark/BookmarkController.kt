package com.neup.server.bookmark

import com.neup.server.auth.userId
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/posts/{postId}/bookmarks")
class BookmarkController(private val bookmarkService: BookmarkService) {

    @PostMapping
    fun addBookmark(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt
    ): BookmarkResponse = bookmarkService.add(jwt.userId(), postId)

    @DeleteMapping
    fun removeBookmark(
        @PathVariable postId: Long,
        @AuthenticationPrincipal jwt: Jwt
    ): BookmarkResponse = bookmarkService.remove(jwt.userId(), postId)
}
