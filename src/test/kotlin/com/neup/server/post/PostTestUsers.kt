package com.neup.server.post

import com.neup.server.auth.AccessTokenProvider
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.post
import java.util.UUID

class PostTestUsers(
    private val mockMvc: MockMvc,
    private val userService: UserService,
    private val accessTokenProvider: AccessTokenProvider
) {

    fun newUserId(): Long = userService.findOrCreate(AuthProvider.KAKAO, UUID.randomUUID().toString())

    fun newAuthorId(): Long {
        val userId = newUserId()
        val nickname = "n" + UUID.randomUUID().toString().replace("-", "").take(10)
        userService.changeNickname(userId, nickname)
        return userId
    }

    fun bearer(dsl: MockHttpServletRequestDsl, userId: Long) {
        dsl.header(HttpHeaders.AUTHORIZATION, "Bearer ${accessTokenProvider.issue(userId).value}")
    }

    fun createPost(userId: Long, body: String = VALID_POST): ResultActionsDsl =
        mockMvc.post("/api/v1/posts") {
            bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    companion object {
        const val VALID_POST = """
            {
              "subjectName": "  뜨개질  ",
              "category": "HOBBY",
              "reason": "실 한 타래가 목도리가 되는 걸 보면\n멈출 수가 없어요.",
              "starters": [
                { "kind": "VIDEO", "title": "첫 목도리 뜨기", "url": "https://www.youtube.com/watch?v=abc" },
                { "kind": "LINK", "title": "실 고르는 법", "url": "http://example.com/yarn" }
              ],
              "nextStep": "동네 뜨개 모임에 가 보기",
              "hooks": ["COMFORT", "HANDMADE_JOY"]
            }
        """

        fun postBody(
            subjectName: String = "뜨개질",
            category: String = "\"HOBBY\"",
            reason: String = "빠진 이유",
            starters: String = "[]",
            nextStep: String = "null",
            hooks: String = "[]"
        ): String =
            """{"subjectName":"$subjectName","category":$category,"reason":"$reason","starters":$starters,"nextStep":$nextStep,"hooks":$hooks}"""

        fun starter(kind: String = "LINK", title: String = "제목", url: String = "https://example.com"): String =
            """{"kind":"$kind","title":"$title","url":"$url"}"""
    }
}
