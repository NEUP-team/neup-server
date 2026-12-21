package com.neup.server.bookmark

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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.post
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class BookmarkControllerTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val bookmarkRepository: BookmarkRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `남의 글을 담으면 담긴 상태가 된다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        addBookmark(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.isBookmarked") { value(true) }
        }
        assertTrue(bookmarkRepository.existsByPostIdAndUserId(postId, readerId))
    }

    @Test
    fun `닉네임을 정하지 않은 사람도 담을 수 있다`() {
        val postId = createPostId(users.newAuthorId())

        addBookmark(postId, users.newUserId()).andExpect {
            status { isOk() }
            jsonPath("$.isBookmarked") { value(true) }
        }
    }

    @Test
    fun `같은 글을 다시 담아도 오류 없이 담긴 상태다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        addBookmark(postId, readerId)

        addBookmark(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.isBookmarked") { value(true) }
        }
    }

    @Test
    fun `풀면 담기지 않은 상태가 되고 담지 않은 글을 풀어도 그대로다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        addBookmark(postId, readerId)

        removeBookmark(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.isBookmarked") { value(false) }
        }
        assertFalse(bookmarkRepository.existsByPostIdAndUserId(postId, readerId))
        removeBookmark(postId, readerId).andExpect {
            status { isOk() }
            jsonPath("$.isBookmarked") { value(false) }
        }
    }

    @Test
    fun `다른 사람이 푼다고 내가 담은 것이 풀리지 않는다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        addBookmark(postId, readerId)

        removeBookmark(postId, users.newAuthorId()).andExpect { status { isOk() } }

        assertTrue(bookmarkRepository.existsByPostIdAndUserId(postId, readerId))
    }

    @Test
    fun `덕분에 빠졌어요를 보내거나 취소해도 담긴 상태가 그대로다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        addBookmark(postId, readerId)

        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }.andExpect { status { isOk() } }
        assertTrue(bookmarkRepository.existsByPostIdAndUserId(postId, readerId))
        mockMvc.delete("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }.andExpect { status { isOk() } }
        assertTrue(bookmarkRepository.existsByPostIdAndUserId(postId, readerId))
    }

    @Test
    fun `로그인 없이 담거나 풀면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.post("/api/v1/posts/$postId/bookmarks").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.delete("/api/v1/posts/$postId/bookmarks").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `위조한 토큰으로 담으면 401로 응답하고 담기지 않는다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.post("/api/v1/posts/$postId/bookmarks") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `내 글을 담거나 풀면 403으로 응답하고 담기지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        addBookmark(postId, authorId).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("CANNOT_BOOKMARK_OWN_POST") }
        }
        removeBookmark(postId, authorId).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("CANNOT_BOOKMARK_OWN_POST") }
        }
        assertFalse(bookmarkRepository.existsByPostIdAndUserId(postId, authorId))
    }

    @Test
    fun `없는 글이면 404로 응답한다`() {
        val readerId = users.newAuthorId()

        addBookmark(Long.MAX_VALUE, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        removeBookmark(Long.MAX_VALUE, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `숫자가 아닌 글 번호는 400으로 응답한다`() {
        mockMvc.post("/api/v1/posts/abc/bookmarks") { users.bearer(this, users.newAuthorId()) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `탈퇴 등으로 없는 사용자의 토큰이면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        addBookmark(postId, Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        removeBookmark(postId, Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `한 사람이 1분에 21번째로 바꾸면 429로 응답한다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        repeat(10) {
            addBookmark(postId, readerId).andExpect { status { isOk() } }
            removeBookmark(postId, readerId).andExpect { status { isOk() } }
        }

        addBookmark(postId, readerId).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
        assertFalse(bookmarkRepository.existsByPostIdAndUserId(postId, readerId))
    }

    private fun addBookmark(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, userId) }

    private fun removeBookmark(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/posts/$postId/bookmarks") { users.bearer(this, userId) }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
