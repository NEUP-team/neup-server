package com.neup.server.user

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetUserProfileTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `로그인 없이 소개 글이 있는 사람의 번호와 닉네임만 준다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId)
        val nickname = userService.getMe(authorId).nickname

        mockMvc.get("/api/v1/users/$authorId").andExpect {
            status { isOk() }
            jsonPath("$.id") { value(authorId) }
            jsonPath("$.nickname") { value(nickname) }
            jsonPath("$.thanksCount") { doesNotExist() }
            jsonPath("$.bookmarkCount") { doesNotExist() }
            jsonPath("$.thankedPostCount") { doesNotExist() }
            jsonPath("$.postCount") { doesNotExist() }
        }
    }

    @Test
    fun `로그인한 사람이 자기 번호로 봐도 같은 형태로 준다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId)

        mockMvc.get("/api/v1/users/$authorId") { users.bearer(this, authorId) }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(authorId) }
        }
    }

    @Test
    fun `글을 쓰지 않은 사람과 없는 사람은 똑같이 404로 응답한다`() {
        val noPostAuthorId = users.newAuthorId()
        val noNicknameUserId = users.newUserIdWithoutNickname(userRepository)
        val bodies = listOf(noPostAuthorId, noNicknameUserId, Long.MAX_VALUE, 0L, -1L).map { userId ->
            mockMvc.get("/api/v1/users/$userId").andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("USER_NOT_FOUND") }
            }.andReturn().response.contentAsString
        }
        assertEquals(1, bodies.toSet().size)
    }

    @Test
    fun `글을 모두 지운 사람은 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }

        mockMvc.get("/api/v1/users/$authorId").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("USER_NOT_FOUND") }
        }
    }

    @Test
    fun `지운 글이 있어도 남은 글이 있으면 보인다`() {
        val authorId = users.newAuthorId()
        val deletedPostId = createPostId(authorId)
        createPostId(authorId)
        mockMvc.delete("/api/v1/posts/$deletedPostId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }

        mockMvc.get("/api/v1/users/$authorId").andExpect { status { isOk() } }
    }

    @Test
    fun `숫자가 아닌 번호는 400으로 응답한다`() {
        listOf("abc", "1.5", "99999999999999999999").forEach { userId ->
            mockMvc.get("/api/v1/users/$userId").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId)

        mockMvc.get("/api/v1/users/$authorId") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `내 정보 주소는 여전히 로그인이 필요하다`() {
        mockMvc.get("/api/v1/users/me").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun createPostId(authorId: Long): Long {
        val response = users.createPost(authorId, postBody()).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
