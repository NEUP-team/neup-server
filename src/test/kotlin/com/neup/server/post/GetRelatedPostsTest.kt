package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.dao.QueryTimeoutException
import org.springframework.data.domain.Limit
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetRelatedPostsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val postRepository: PostRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    // 다른 테스트가 남긴 글이 겹치는 글로 섞이지 않게 비웁니다.
    @BeforeEach
    fun clearPosts() {
        jdbcTemplate.update("delete from posts")
    }

    @Test
    fun `포인트가 많이 겹치는 순으로, 같으면 최신순으로 주고 하나도 안 겹치는 글은 뺀다`() {
        val postId = createPostId(hooks = listOf("COMFORT", "CUTENESS", "WORLDVIEW"))
        val three = createPostId(hooks = listOf("WORLDVIEW", "CUTENESS", "COMFORT"))
        val oldTwo = createPostId(hooks = listOf("COMFORT", "CUTENESS", "GROWTH_STORY"))
        val oldOne = createPostId(hooks = listOf("COMFORT"))
        val newTwo = createPostId(hooks = listOf("CUTENESS", "WORLDVIEW"))
        createPostId(hooks = listOf("GROWTH_STORY", "RELATIONSHIP"))
        createPostId(hooks = emptyList())
        val newOne = createPostId(hooks = listOf("WORLDVIEW", "RELATIONSHIP"))

        val page = getPage(postId, "")
        assertEquals(listOf(three, newTwo, oldTwo, newOne, oldOne), ids(page))
        assertNull(nextCursor(page))
    }

    @Test
    fun `3개까지 받은 뒤 nextCursor와 다른 size로 이어서 받아도 빠지거나 겹치는 글이 없다`() {
        val postId = createPostId(hooks = listOf("COMFORT", "CUTENESS"))
        val ones = List(4) { createPostId(hooks = listOf("COMFORT")) }
        val twos = List(4) { createPostId(hooks = listOf("COMFORT", "CUTENESS")) }
        val expected = twos.reversed() + ones.reversed()

        val firstPage = getPage(postId, "size=3")
        assertEquals(expected.subList(0, 3), ids(firstPage))
        val secondPage = getPage(postId, "size=2&cursor=${assertNotNull(nextCursor(firstPage))}")
        assertEquals(expected.subList(3, 5), ids(secondPage))
        val lastPage = getPage(postId, "size=3&cursor=${assertNotNull(nextCursor(secondPage))}")
        assertEquals(expected.subList(5, 8), ids(lastPage))
        assertNull(nextCursor(lastPage))
    }

    @Test
    fun `로그인하면 내 글을 빼고, 로그인하지 않으면 모두 준다`() {
        val viewerId = users.newAuthorId()
        val postId = createPostId(hooks = listOf("COMFORT"))
        val viewerPostId = createPostId(viewerId, listOf("COMFORT"))
        val otherPostId = createPostId(hooks = listOf("COMFORT"))

        assertEquals(listOf(otherPostId), ids(getPage(postId, "", viewerId)))
        assertEquals(listOf(otherPostId, viewerPostId), ids(getPage(postId, "")))
    }

    @Test
    fun `내 글에서 봐도 내 다른 글은 빠진다`() {
        val viewerId = users.newAuthorId()
        val postId = createPostId(viewerId, listOf("COMFORT"))
        createPostId(viewerId, listOf("COMFORT"))
        val otherPostId = createPostId(hooks = listOf("COMFORT"))

        assertEquals(listOf(otherPostId), ids(getPage(postId, "", viewerId)))
    }

    @Test
    fun `지운 글은 빠진다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(hooks = listOf("COMFORT"))
        val deletedPostId = createPostId(authorId, listOf("COMFORT"))
        val keptPostId = createPostId(authorId, listOf("COMFORT"))
        deletePost(authorId, deletedPostId)

        assertEquals(listOf(keptPostId), ids(getPage(postId, "")))
    }

    @Test
    fun `포인트를 고치면 바뀐 포인트로 찾는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, listOf("COMFORT"))
        createPostId(hooks = listOf("COMFORT"))
        val worldviewPostId = createPostId(hooks = listOf("WORLDVIEW"))
        mockMvc.put("/api/v1/posts/$postId") {
            users.bearer(this, authorId)
            contentType = MediaType.APPLICATION_JSON
            content = postBody(hooks = hooksJson(listOf("WORLDVIEW")))
        }.andExpect { status { isOk() } }

        assertEquals(listOf(worldviewPostId), ids(getPage(postId, "")))
    }

    @Test
    fun `고른 포인트가 없거나 겹치는 글이 없으면 빈 목록을 준다`() {
        val noHookPostId = createPostId(hooks = emptyList())
        val alonePostId = createPostId(hooks = listOf("COMFORT"))

        listOf(noHookPostId, alonePostId).forEach { postId ->
            val page = getPage(postId, "")
            assertEquals(emptyList(), ids(page))
            assertNull(nextCursor(page))
        }
    }

    @Test
    fun `항목은 구경하기 목록과 같은 형태다`() {
        val postId = createPostId(hooks = listOf("COMFORT"))
        val authorId = users.newAuthorId()
        createPostId(authorId, listOf("COMFORT", "CUTENESS"))

        mockMvc.get("/api/v1/posts/$postId/related-posts").andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].author.id") { value(authorId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].category") { value("HOBBY") }
            jsonPath("$.items[0].hooks[0]") { value("CUTENESS") }
            jsonPath("$.items[0].thanksCount") { value(0) }
            jsonPath("$.items[0].guides") { doesNotExist() }
            jsonPath("$.items[0].isMine") { doesNotExist() }
        }
    }

    @Test
    fun `size를 빼면 20개까지 준다`() {
        val postId = createPostId(hooks = listOf("COMFORT"))
        repeat(21) { createPostId(hooks = listOf("COMFORT")) }

        val page = getPage(postId, "")
        assertEquals(20, ids(page).size)
        assertNotNull(nextCursor(page))
    }

    @Test
    fun `없는 글과 지운 글은 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val deletedPostId = createPostId(authorId, listOf("COMFORT"))
        deletePost(authorId, deletedPostId)

        listOf(deletedPostId, Long.MAX_VALUE, 0L, -1L).forEach { postId ->
            mockMvc.get("/api/v1/posts/$postId/related-posts").andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("POST_NOT_FOUND") }
            }
        }
    }

    @Test
    fun `잘못된 번호와 쿼리는 400으로 응답한다`() {
        val postId = createPostId(hooks = listOf("COMFORT"))
        val invalidCursors = listOf("", "abc", "1", "1_", "_1", "0_1", "1_0", "-1_1", "1_-1", "1_1_1", "1_1 or 1=1")
        val overflowCursors = listOf("1_9223372036854775808", "9223372036854775808_1")
        (invalidCursors + overflowCursors).forEach { cursor ->
            mockMvc.get("/api/v1/posts/$postId/related-posts") { param("cursor", cursor) }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
        listOf("0", "51", "abc").forEach { size ->
            mockMvc.get("/api/v1/posts/$postId/related-posts") { param("size", size) }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
        mockMvc.get("/api/v1/posts/abc/related-posts").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        val postId = createPostId(hooks = listOf("COMFORT"))

        mockMvc.get("/api/v1/posts/$postId/related-posts") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `겹치는 글 세기가 오래 걸리면 끝까지 기다리지 않고 멈춘다`() {
        val dataSource = assertNotNull(jdbcTemplate.dataSource)
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            connection.createStatement().use { it.execute("lock table post_hooks in access exclusive mode") }
            try {
                assertTimeoutPreemptively(Duration.ofSeconds(20)) {
                    assertFailsWith<QueryTimeoutException> {
                        postRepository.findRelatedRanks(
                            postId = 1,
                            hooks = setOf(PostHook.COMFORT),
                            viewerId = null,
                            cursorCount = null,
                            cursorPostId = null,
                            limit = Limit.of(1)
                        )
                    }
                }
            } finally {
                connection.rollback()
            }
        }
    }

    private fun getPage(postId: Long, query: String, viewerId: Long? = null): String =
        mockMvc.get("/api/v1/posts/$postId/related-posts?$query") {
            if (viewerId != null) users.bearer(this, viewerId)
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun nextCursor(page: String): String? = JsonPath.read<String?>(page, "$.nextCursor")

    private fun createPostId(authorId: Long = users.newAuthorId(), hooks: List<String>): Long {
        val body = postBody(hooks = hooksJson(hooks))
        val response = users.createPost(authorId, body).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }

    private fun hooksJson(hooks: List<String>): String = hooks.joinToString(",", "[", "]") { "\"$it\"" }

    private fun deletePost(authorId: Long, postId: Long) {
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }
    }
}