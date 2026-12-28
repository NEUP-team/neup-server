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
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetMyPostsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val postRepository: PostRepository,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val clock: Clock,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내가 쓴 글만 최신순으로 주고 nextCursor로 다음 페이지를 이어 준다`() {
        val myId = users.newAuthorId()
        val otherId = users.newAuthorId()
        val myPostIds = mutableListOf<Long>()
        repeat(3) {
            myPostIds += createPostId(myId)
            createPostId(otherId)
        }

        val firstPage = getMyPage(myId, "size=2")
        assertEquals(listOf(myPostIds[2], myPostIds[1]), ids(firstPage))
        val nextCursor = JsonPath.read<String>(firstPage, "$.nextCursor")
        val lastPage = getMyPage(myId, "cursor=$nextCursor&size=2")
        assertEquals(listOf(myPostIds[0]), ids(lastPage))
        assertNull(JsonPath.read<String?>(lastPage, "$.nextCursor"))
        // 남은 것이 없는데 다음 페이지가 있다고 알리지 않습니다.
        assertNull(JsonPath.read<String?>(getMyPage(myId, "size=3"), "$.nextCursor"))
    }

    @Test
    fun `항목은 구경하기 목록과 같은 형태이고 작성자는 나다`() {
        val myId = users.newAuthorId()
        val postId = createPostId(myId)

        mockMvc.get("/api/v1/users/me/posts") { users.bearer(this, myId) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(postId) }
            jsonPath("$.items[0].author.id") { value(myId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].category") { value("HOBBY") }
            jsonPath("$.items[0].thanksCount") { value(0) }
            jsonPath("$.items[0].createdAt") { exists() }
            jsonPath("$.items[0].guides") { doesNotExist() }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `쓴 글이 없으면 빈 목록을 준다`() {
        val myId = users.newAuthorId()
        createPostId(users.newAuthorId())

        mockMvc.get("/api/v1/users/me/posts") { users.bearer(this, myId) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(0) }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `size를 빼면 20개까지 준다`() {
        val myId = users.newAuthorId()
        // 글쓰기 API는 1시간 10개까지라 저장소로 직접 넣습니다.
        val author = userRepository.findByIdOrNull(myId) ?: error("사용자가 없습니다.")
        repeat(21) {
            val post = Post(
                author = author,
                subjectName = "뜨개질",
                category = PostCategory.HOBBY,
                reason = "빠진 이유",
                nextStep = null,
                guides = emptyList(),
                hooks = emptySet(),
                createdAt = clock.instant()
            )
            postRepository.save(post)
        }

        val page = getMyPage(myId, "")
        assertEquals(20, ids(page).size)
    }

    @Test
    fun `잘못된 쿼리는 400으로 응답한다`() {
        val myId = users.newAuthorId()
        val invalidQueries = listOf("size=0", "size=51", "size=abc", "cursor=abc", "cursor=0", "cursor=-1")
        invalidQueries.forEach { query ->
            mockMvc.get("/api/v1/users/me/posts?$query") { users.bearer(this, myId) }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `로그인 없이 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/posts").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/posts") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `없는 사용자의 토큰이면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/posts") { users.bearer(this, Long.MAX_VALUE) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun getMyPage(userId: Long, query: String): String =
        mockMvc.get("/api/v1/users/me/posts?$query") { users.bearer(this, userId) }
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsString

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun createPostId(authorId: Long): Long {
        val response = users.createPost(authorId, postBody()).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
