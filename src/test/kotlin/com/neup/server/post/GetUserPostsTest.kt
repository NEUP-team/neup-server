package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserRepository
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
import kotlin.test.assertEquals
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetUserPostsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userRepository: UserRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `로그인 없이 그 사람이 쓴 글만 최신순으로 주고 nextCursor로 다음 페이지를 이어 준다`() {
        val authorId = users.newAuthorId()
        val otherId = users.newAuthorId()
        val authorPostIds = mutableListOf<Long>()
        repeat(3) {
            authorPostIds += createPostId(authorId)
            createPostId(otherId)
        }

        val firstPage = getUserPage(authorId, "size=2")
        assertEquals(listOf(authorPostIds[2], authorPostIds[1]), ids(firstPage))
        val nextCursor = JsonPath.read<String>(firstPage, "$.nextCursor")
        val lastPage = getUserPage(authorId, "cursor=$nextCursor&size=2")
        assertEquals(listOf(authorPostIds[0]), ids(lastPage))
        assertNull(JsonPath.read<String?>(lastPage, "$.nextCursor"))
    }

    @Test
    fun `항목은 구경하기 목록과 같은 형태이고 작성자는 그 사람이다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        mockMvc.get("/api/v1/users/$authorId/posts").andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(postId) }
            jsonPath("$.items[0].author.id") { value(authorId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].thanksCount") { value(0) }
            jsonPath("$.items[0].guides") { doesNotExist() }
            jsonPath("$.items[0].isMine") { doesNotExist() }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `지운 글은 빠진다`() {
        val authorId = users.newAuthorId()
        val keptPostId = createPostId(authorId)
        val deletedPostId = createPostId(authorId)
        deletePost(authorId, deletedPostId)

        assertEquals(listOf(keptPostId), ids(getUserPage(authorId, "")))
    }

    @Test
    fun `글을 쓰지 않은 사람과 없는 사람과 글을 모두 지운 사람은 똑같이 404로 응답한다`() {
        val noPostAuthorId = users.newAuthorId()
        val noNicknameUserId = users.newUserIdWithoutNickname(userRepository)
        val allDeletedAuthorId = users.newAuthorId()
        deletePost(allDeletedAuthorId, createPostId(allDeletedAuthorId))
        val userIds = listOf(noPostAuthorId, noNicknameUserId, allDeletedAuthorId, Long.MAX_VALUE, 0L)

        val bodies = userIds.map { userId ->
            mockMvc.get("/api/v1/users/$userId/posts").andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("USER_NOT_FOUND") }
            }.andReturn().response.contentAsString
        }
        assertEquals(1, bodies.toSet().size)
    }

    @Test
    fun `잘못된 번호와 쿼리는 400으로 응답한다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId)
        val invalidQueries = listOf("size=0", "size=51", "size=abc", "cursor=abc", "cursor=0", "cursor=-1")
        invalidQueries.forEach { query ->
            mockMvc.get("/api/v1/users/$authorId/posts?$query").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
        mockMvc.get("/api/v1/users/abc/posts").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId)

        mockMvc.get("/api/v1/users/$authorId/posts") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `내 글 목록 주소는 여전히 로그인이 필요하다`() {
        mockMvc.get("/api/v1/users/me/posts").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun getUserPage(userId: Long, query: String): String =
        mockMvc.get("/api/v1/users/$userId/posts?$query")
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsString

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun createPostId(authorId: Long): Long {
        val response = users.createPost(authorId, postBody()).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }

    private fun deletePost(authorId: Long, postId: Long) {
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }
    }
}
