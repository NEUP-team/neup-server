package com.neup.server.comment

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import org.hamcrest.Matchers
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class CreateCommentTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userRepository: UserRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `댓글을 쓰면 앞뒤 공백을 지워 저장하고 201로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        createComment(postId, readerId, commentBody("  덕분에\\n첫 목도리 떴어요!  ")).andExpect {
            status { isCreated() }
            jsonPath("$.id") { isNumber() }
            jsonPath("$.author.id") { value(readerId) }
            jsonPath("$.author.nickname") { isString() }
            jsonPath("$.content") { value("덕분에\n첫 목도리 떴어요!") }
            jsonPath("$.isPostAuthor") { value(false) }
            jsonPath("$.hasSentThanks") { value(false) }
            jsonPath("$.isMine") { value(true) }
            jsonPath("$.createdAt") { value(Matchers.endsWith("Z")) }
        }
    }

    @Test
    fun `글쓴이가 쓰면 isPostAuthor, 덕분에 보낸 사람이 쓰면 hasSentThanks가 true다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }

        createComment(postId, authorId).andExpect {
            status { isCreated() }
            jsonPath("$.isPostAuthor") { value(true) }
        }
        createComment(postId, readerId).andExpect {
            status { isCreated() }
            jsonPath("$.hasSentThanks") { value(true) }
        }
    }

    @Test
    fun `200자는 되고 201자나 공백뿐인 내용은 400으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        createComment(postId, readerId, commentBody("가".repeat(200))).andExpect { status { isCreated() } }
        listOf(commentBody("가".repeat(201)), commentBody("   "), commentBody(""), """{}""", """{"content":null}""")
            .forEach { body ->
                createComment(postId, readerId, body).andExpect {
                    status { isBadRequest() }
                    jsonPath("$.code") { value("INVALID_REQUEST") }
                }
            }
    }

    @Test
    fun `제어 문자나 글자 방향을 바꾸는 문자가 있으면 400으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        listOf("\\u0000", "\\t", "\\r", "\\u202E", "\\u2066").forEach { forbidden ->
            createComment(postId, readerId, commentBody("내용${forbidden}내용")).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `로그인 없이 쓰거나 위조한 토큰으로 쓰면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.post("/api/v1/posts/$postId/comments") {
            contentType = MediaType.APPLICATION_JSON
            content = commentBody()
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.post("/api/v1/posts/$postId/comments") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
            contentType = MediaType.APPLICATION_JSON
            content = commentBody()
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `탈퇴 등으로 없는 사용자의 토큰이면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        createComment(postId, Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `닉네임을 정하지 않은 사람이 쓰면 403으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        createComment(postId, users.newUserIdWithoutNickname(userRepository)).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("NICKNAME_REQUIRED") }
        }
    }

    @Test
    fun `없는 글이면 404, 숫자가 아닌 글 번호는 400으로 응답한다`() {
        val readerId = users.newAuthorId()

        createComment(Long.MAX_VALUE, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        mockMvc.post("/api/v1/posts/abc/comments") {
            users.bearer(this, readerId)
            contentType = MediaType.APPLICATION_JSON
            content = commentBody()
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `한 사람이 1분에 11번째로 쓰면 429로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        repeat(10) {
            createComment(postId, readerId).andExpect { status { isCreated() } }
        }

        createComment(postId, readerId).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
    }

    private fun createComment(postId: Long, userId: Long, body: String = commentBody()): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun commentBody(content: String = "덕분에 빠졌어요"): String = """{"content":"$content"}"""

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
