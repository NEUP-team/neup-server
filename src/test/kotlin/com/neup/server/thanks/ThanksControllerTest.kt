package com.neup.server.thanks

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ThanksControllerTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userRepository: UserRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `덕분에 빠졌어요를 보내면 수가 늘고 글 상세와 목록에 반영된다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        sendThanks(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.isThanked") { value(true) }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.thanksCount") { value(1) }
        }
        mockMvc.get("/api/v1/posts?size=50").andExpect {
            jsonPath("$.items[?(@.id == $postId)].thanksCount") { value(1) }
        }
    }

    @Test
    fun `같은 글에 다시 보내도 한 번으로 센다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        sendThanks(postId, readerId)
        sendThanks(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.isThanked") { value(true) }
        }
    }

    @Test
    fun `보낸 것을 취소하면 수가 줄고 보내지 않은 글을 취소해도 그대로다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        sendThanks(postId, readerId)

        cancelThanks(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.thanksCount") { value(0) }
            jsonPath("$.isThanked") { value(false) }
        }
        cancelThanks(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.thanksCount") { value(0) }
        }
    }

    @Test
    fun `로그인 없이 보내거나 취소하면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.post("/api/v1/posts/$postId/thanks").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.delete("/api/v1/posts/$postId/thanks").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `위조한 토큰으로 보내면 401로 응답하고 수는 그대로다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.post("/api/v1/posts/$postId/thanks") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.thanksCount") { value(0) }
        }
    }

    @Test
    fun `닉네임을 정하지 않은 사람이 보내면 403으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        sendThanks(postId, users.newUserIdWithoutNickname(userRepository)).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("NICKNAME_REQUIRED") }
        }
    }

    @Test
    fun `내 글에 보내거나 취소하면 403으로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        sendThanks(postId, authorId).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("CANNOT_THANK_OWN_POST") }
        }
        cancelThanks(postId, authorId).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("CANNOT_THANK_OWN_POST") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.thanksCount") { value(0) }
        }
    }

    @Test
    fun `없는 글이면 404로 응답한다`() {
        val readerId = users.newAuthorId()

        sendThanks(Long.MAX_VALUE, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        cancelThanks(Long.MAX_VALUE, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `숫자가 아닌 글 번호는 400으로 응답한다`() {
        mockMvc.post("/api/v1/posts/abc/thanks") { users.bearer(this, users.newAuthorId()) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `탈퇴 등으로 없는 사용자의 토큰이면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        sendThanks(postId, Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        cancelThanks(postId, Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `한 사람이 1분에 11번째로 바꾸면 429로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        repeat(5) {
            sendThanks(postId, readerId).andExpect { status { isOk() } }
            cancelThanks(postId, readerId).andExpect { status { isOk() } }
        }

        sendThanks(postId, readerId).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.thanksCount") { value(0) }
        }
    }

    private fun sendThanks(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, userId) }

    private fun cancelThanks(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/posts/$postId/thanks") { users.bearer(this, userId) }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
