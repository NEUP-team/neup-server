package com.neup.server.comment

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class DeleteCommentTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내 댓글을 지우면 204로 응답하고 목록에서 빠진다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val commentId = createCommentId(postId, readerId)
        val keptId = createCommentId(postId, readerId)

        deleteComment(postId, commentId, readerId).andExpect {
            status { isNoContent() }
            content { string("") }
        }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(keptId) }
        }
    }

    @Test
    fun `글 상세의 댓글 수는 쓰면 늘고 지우면 준다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.commentCount") { value(0) }
        }
        val commentId = createCommentId(postId, readerId)
        createCommentId(postId, readerId)
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.commentCount") { value(2) }
        }

        deleteComment(postId, commentId, readerId)

        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.commentCount") { value(1) }
        }
    }

    @Test
    fun `이미 지운 댓글을 다시 지우면 404로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val commentId = createCommentId(postId, readerId)
        deleteComment(postId, commentId, readerId)

        deleteComment(postId, commentId, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("COMMENT_NOT_FOUND") }
        }
    }

    @Test
    fun `남의 댓글은 글쓴이라도 지울 수 없고 403으로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val commentId = createCommentId(postId, users.newAuthorId())

        deleteComment(postId, commentId, authorId).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("FORBIDDEN") }
        }
        deleteComment(postId, commentId, users.newAuthorId()).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("FORBIDDEN") }
        }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items.length()") { value(1) }
        }
    }

    @Test
    fun `다른 글 주소로 지우려 하면 404로 응답하고 댓글은 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val otherPostId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val commentId = createCommentId(postId, readerId)

        deleteComment(otherPostId, commentId, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("COMMENT_NOT_FOUND") }
        }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items.length()") { value(1) }
        }
    }

    @Test
    fun `없는 글이나 없는 댓글이면 404로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        deleteComment(Long.MAX_VALUE, 1, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        deleteComment(postId, Long.MAX_VALUE, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("COMMENT_NOT_FOUND") }
        }
    }

    @Test
    fun `로그인 없이 지우거나 위조한 토큰·없는 사용자로 지우면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val commentId = createCommentId(postId, users.newAuthorId())

        mockMvc.delete("/api/v1/posts/$postId/comments/$commentId").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.delete("/api/v1/posts/$postId/comments/$commentId") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        deleteComment(postId, commentId, Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items.length()") { value(1) }
        }
    }

    @Test
    fun `숫자가 아닌 댓글 번호는 400으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.delete("/api/v1/posts/$postId/comments/abc") { users.bearer(this, users.newAuthorId()) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `쓰기와 지우기를 합쳐 1분에 11번째면 429로 응답하고 댓글은 남는다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        repeat(4) {
            val commentId = createCommentId(postId, readerId)
            deleteComment(postId, commentId, readerId).andExpect { status { isNoContent() } }
        }
        createCommentId(postId, readerId)
        val commentId = createCommentId(postId, readerId)

        deleteComment(postId, commentId, readerId).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items.length()") { value(2) }
        }
    }

    private fun deleteComment(postId: Long, commentId: Long, userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/posts/$postId/comments/$commentId") { users.bearer(this, userId) }

    private fun createCommentId(postId: Long, userId: Long): Long {
        val body = mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"content":"댓글"}"""
        }.andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
