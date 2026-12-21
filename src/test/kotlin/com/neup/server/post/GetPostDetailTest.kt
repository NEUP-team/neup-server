package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetPostDetailTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `로그인 없이 글 상세를 보면 isMine은 false다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        mockMvc.get("/api/v1/posts/$postId").andExpect {
            status { isOk() }
            jsonPath("$.id") { value(postId) }
            jsonPath("$.author.id") { value(authorId) }
            jsonPath("$.author.nickname") { isString() }
            jsonPath("$.subjectName") { value("뜨개질") }
            jsonPath("$.starters.length()") { value(2) }
            jsonPath("$.starters[0].title") { value("첫 목도리 뜨기") }
            jsonPath("$.hooks[0]") { value("HANDMADE_JOY") }
            jsonPath("$.nextStep") { value("동네 뜨개 모임에 가 보기") }
            jsonPath("$.isThanked") { value(false) }
            jsonPath("$.isBookmarked") { value(false) }
            jsonPath("$.isMine") { value(false) }
            jsonPath("$.createdAt") { value(org.hamcrest.Matchers.endsWith("Z")) }
        }
    }

    @Test
    fun `쓴 사람이 보면 isMine은 true, 다른 사람이 보면 false다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect {
            status { isOk() }
            jsonPath("$.isMine") { value(true) }
        }
        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, users.newUserId()) }.andExpect {
            status { isOk() }
            jsonPath("$.isMine") { value(false) }
        }
    }

    @Test
    fun `덕분에 빠졌어요를 보낸 사람이 보면 isThanked는 true, 다른 사람과 비로그인은 false다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }

        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, readerId) }.andExpect {
            status { isOk() }
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.isThanked") { value(true) }
        }
        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, users.newAuthorId()) }.andExpect {
            jsonPath("$.isThanked") { value(false) }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.isThanked") { value(false) }
        }
    }

    @Test
    fun `담아 둔 사람이 보면 isBookmarked는 true, 다른 사람과 비로그인은 false다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, readerId) }.andExpect { status { isOk() } }

        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, readerId) }.andExpect {
            status { isOk() }
            jsonPath("$.isBookmarked") { value(true) }
        }
        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, users.newAuthorId()) }.andExpect {
            jsonPath("$.isBookmarked") { value(false) }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.isBookmarked") { value(false) }
        }
    }

    @Test
    fun `담은 것을 풀면 isBookmarked가 false로 돌아온다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, readerId) }.andExpect { status { isOk() } }
        mockMvc.delete("/api/v1/posts/$postId/bookmarks") { users.bearer(this, readerId) }.andExpect { status { isOk() } }

        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, readerId) }.andExpect {
            jsonPath("$.isBookmarked") { value(false) }
        }
    }

    @Test
    fun `없는 글이면 404로 응답한다`() {
        mockMvc.get("/api/v1/posts/${Long.MAX_VALUE}").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `숫자가 아닌 글 번호는 400으로 응답한다`() {
        mockMvc.get("/api/v1/posts/abc").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `잘못된 토큰으로 보면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.get("/api/v1/posts/$postId") { header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value") }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
