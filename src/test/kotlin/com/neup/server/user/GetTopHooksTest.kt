package com.neup.server.user

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostRepository
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.dao.QueryTimeoutException
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetTopHooksTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val postRepository: PostRepository,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `많이 고른 포인트부터 3개까지만 준다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId, listOf("COMFORT", "CUTENESS", "WORLDVIEW"))
        createPostId(authorId, listOf("COMFORT", "CUTENESS", "WORLDVIEW"))
        createPostId(authorId, listOf("COMFORT", "CUTENESS"))
        createPostId(authorId, listOf("COMFORT", "GROWTH_STORY"))

        assertTopHooks(authorId, listOf("COMFORT", "CUTENESS", "WORLDVIEW"))
    }

    @Test
    fun `고른 수가 같으면 최근 글의 포인트가 먼저이고 같은 글이면 값 목록 순서다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId, listOf("GROWTH_STORY", "TWIST_CHARM"))
        createPostId(authorId, listOf("COMFORT", "CUTENESS"))

        assertTopHooks(authorId, listOf("CUTENESS", "COMFORT", "GROWTH_STORY"))
    }

    @Test
    fun `글이 하나뿐이어도 그 글의 포인트를 준다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId, listOf("RELATIONSHIP"))

        assertTopHooks(authorId, listOf("RELATIONSHIP"))
    }

    @Test
    fun `고른 포인트가 없으면 빈 목록이다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId, emptyList())

        assertTopHooks(authorId, emptyList())
    }

    @Test
    fun `글을 쓰지 않은 나는 빈 목록을 받는다`() {
        assertEquals(emptyList(), myTopHooks(users.newUserId()))
    }

    @Test
    fun `지운 글과 남의 글과 담아 둔 글의 포인트는 세지 않는다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId, listOf("COMFORT"))
        val deletedPostId = createPostId(authorId, listOf("WORLDVIEW"))
        mockMvc.delete("/api/v1/posts/$deletedPostId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }
        val otherPostId = createPostId(users.newAuthorId(), listOf("CUTENESS"))
        mockMvc.post("/api/v1/posts/$otherPostId/bookmarks") { users.bearer(this, authorId) }.andExpect { status { isOk() } }

        assertTopHooks(authorId, listOf("COMFORT"))
    }

    @Test
    fun `글의 포인트를 고치면 고친 값으로 센다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, listOf("COMFORT"))
        mockMvc.put("/api/v1/posts/$postId") {
            users.bearer(this, authorId)
            contentType = MediaType.APPLICATION_JSON
            content = postBody(hooks = hooksJson(listOf("WORLDVIEW")))
        }.andExpect { status { isOk() } }

        assertTopHooks(authorId, listOf("WORLDVIEW"))
    }

    @Test
    fun `포인트 세기가 오래 걸리면 끝까지 기다리지 않고 멈춘다`() {
        val dataSource = assertNotNull(jdbcTemplate.dataSource)
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            connection.createStatement().use { it.execute("lock table post_hooks in access exclusive mode") }
            try {
                assertTimeoutPreemptively(Duration.ofSeconds(20)) {
                    assertFailsWith<QueryTimeoutException> { postRepository.findHookCountsByAuthorId(1) }
                }
            } finally {
                connection.rollback()
            }
        }
    }

    private fun assertTopHooks(authorId: Long, expected: List<String>) {
        val profile = mockMvc.get("/api/v1/users/$authorId").andExpect { status { isOk() } }.andReturn().response.contentAsString
        assertEquals(expected, topHooks(profile))
        assertEquals(expected, myTopHooks(authorId))
    }

    private fun myTopHooks(userId: Long): List<String> {
        val stats = mockMvc.get("/api/v1/users/me/stats") { users.bearer(this, userId) }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        return topHooks(stats)
    }

    private fun topHooks(body: String): List<String> = JsonPath.read(body, "$.topHooks")

    private fun createPostId(authorId: Long, hooks: List<String>): Long {
        val body = postBody(hooks = hooksJson(hooks))
        val response = users.createPost(authorId, body).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }

    private fun hooksJson(hooks: List<String>): String = hooks.joinToString(",", "[", "]") { "\"$it\"" }
}
