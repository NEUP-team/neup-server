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
import org.springframework.data.domain.PageRequest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetPostsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val postRepository: PostRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    // 다른 테스트가 남긴 글이 전체 수에 섞이지 않게 비웁니다.
    @BeforeEach
    fun clearPosts() {
        jdbcTemplate.update("delete from posts")
    }

    @Test
    fun `최신 글부터 페이지 번호에 맞는 글과 전체 수를 준다`() {
        val postIds = createPostIds(5).reversed()

        assertPage(getPage("page=1&size=2"), postIds.subList(0, 2), page = 1, totalPages = 3, totalCount = 5)
        assertPage(getPage("page=2&size=2"), postIds.subList(2, 4), page = 2, totalPages = 3, totalCount = 5)
        assertPage(getPage("page=3&size=2"), postIds.subList(4, 5), page = 3, totalPages = 3, totalCount = 5)
    }

    @Test
    fun `글 수가 size로 나누어떨어지면 빈 페이지를 더하지 않는다`() {
        val postIds = createPostIds(4).reversed()

        assertPage(getPage("page=2&size=2"), postIds.subList(2, 4), page = 2, totalPages = 2, totalCount = 4)
    }

    @Test
    fun `마지막보다 큰 페이지는 빈 목록과 전체 수를 준다`() {
        createPostIds(3)

        listOf(3, Int.MAX_VALUE).forEach { page ->
            assertPage(getPage("page=$page&size=2"), emptyList(), page = page, totalPages = 2, totalCount = 3)
            assertPage(getPage("page=$page&size=50"), emptyList(), page = page, totalPages = 1, totalCount = 3)
        }
    }

    @Test
    fun `글이 없으면 전체 페이지 수가 0이다`() {
        assertPage(getPage(""), emptyList(), page = 1, totalPages = 0, totalCount = 0)
    }

    @Test
    fun `목록 항목은 카드에 필요한 필드만 담는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, PostTestUsers.VALID_POST)

        mockMvc.get("/api/v1/posts").andExpect {
            status { isOk() }
            jsonPath("$.items[0].id") { value(postId) }
            jsonPath("$.items[0].author.id") { value(authorId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].category") { value("HOBBY") }
            jsonPath("$.items[0].hooks[0]") { value("HANDMADE_JOY") }
            jsonPath("$.items[0].thanksCount") { value(0) }
            jsonPath("$.items[0].createdAt") { exists() }
            jsonPath("$.items[0].guides") { doesNotExist() }
            jsonPath("$.items[0].isMine") { doesNotExist() }
        }
    }

    @Test
    fun `종류와 빠지는 포인트로 거르면 둘 다 맞는 글만 주고 전체 수도 맞는 글만 센다`() {
        val authorId = users.newAuthorId()
        val hobbyComfort = createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = "[\"COMFORT\"]"))
        val hobbyGrowth = createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = "[\"GROWTH_STORY\"]"))
        val idolComfort = createPostId(authorId, postBody(category = "\"IDOL\"", hooks = "[\"COMFORT\",\"CUTENESS\"]"))

        assertPage(getPage("category=HOBBY"), listOf(hobbyGrowth, hobbyComfort), page = 1, totalPages = 1, totalCount = 2)
        assertPage(getPage("hook=COMFORT"), listOf(idolComfort, hobbyComfort), page = 1, totalPages = 1, totalCount = 2)
        assertPage(getPage("category=HOBBY&hook=COMFORT"), listOf(hobbyComfort), page = 1, totalPages = 1, totalCount = 1)
        assertPage(getPage("category=GOODS"), emptyList(), page = 1, totalPages = 0, totalCount = 0)
        assertPage(getPage("hook=COMFORT&page=2&size=1"), listOf(hobbyComfort), page = 2, totalPages = 2, totalCount = 2)
    }

    @Test
    fun `빠지는 포인트를 여러 개 고르면 모두 있는 글만 주고 전체 수도 그 글만 센다`() {
        val authorId = users.newAuthorId()
        val exactId = createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = "[\"COMFORT\",\"CUTENESS\"]"))
        val comfortHooks = "[\"COMFORT\",\"WORLDVIEW\"]"
        createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = comfortHooks))
        createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = "[\"CUTENESS\"]"))
        createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = "[]"))
        val moreHooks = "[\"COMFORT\",\"CUTENESS\",\"RELATIONSHIP\"]"
        val moreId = createPostId(authorId, postBody(category = "\"IDOL\"", hooks = moreHooks))
        val query = "hook=COMFORT&hook=CUTENESS"

        assertPage(getPage(query), listOf(moreId, exactId), page = 1, totalPages = 1, totalCount = 2)
        assertPage(getPage("$query&page=2&size=1"), listOf(exactId), page = 2, totalPages = 2, totalCount = 2)
        assertPage(getPage("$query&category=IDOL"), listOf(moreId), page = 1, totalPages = 1, totalCount = 1)
        assertPage(getPage("$query&hook=RELATIONSHIP"), listOf(moreId), page = 1, totalPages = 1, totalCount = 1)
        assertPage(getPage("$query&hook=GROWTH_STORY"), emptyList(), page = 1, totalPages = 0, totalCount = 0)
    }

    @Test
    fun `겹치는 빠지는 포인트는 하나로 보고 빈 값은 고르지 않은 것으로 본다`() {
        val authorId = users.newAuthorId()
        val comfortId = createPostId(authorId, postBody(hooks = "[\"COMFORT\"]"))
        val noHookId = createPostId(authorId, postBody(hooks = "[]"))

        listOf("hook=COMFORT&hook=COMFORT", "hook=&hook=COMFORT", "hook=COMFORT&hook=").forEach { query ->
            assertPage(getPage(query), listOf(comfortId), page = 1, totalPages = 1, totalCount = 1)
        }
        listOf("hook=", "hook=&hook=").forEach { query ->
            assertPage(getPage(query), listOf(noHookId, comfortId), page = 1, totalPages = 1, totalCount = 2)
        }
    }

    @Test
    fun `빠지는 포인트는 모두 골라도 되지만 종류 수보다 많이 보내면 400으로 응답한다`() {
        createPostId(users.newAuthorId(), postBody(hooks = "[\"COMFORT\"]"))
        val allHooks = PostHook.entries.joinToString("&") { "hook=${it.name}" }

        assertPage(getPage(allHooks), emptyList(), page = 1, totalPages = 0, totalCount = 0)
        listOf("$allHooks&hook=COMFORT", List(300) { "hook=COMFORT" }.joinToString("&")).forEach { query ->
            mockMvc.get("/api/v1/posts?$query").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `지운 글은 목록과 전체 수에서 빠진다`() {
        val authorId = users.newAuthorId()
        val hooks = "[\"COMFORT\",\"CUTENESS\"]"
        val keptId = createPostId(authorId, postBody(hooks = hooks))
        val deletedId = createPostId(authorId, postBody(hooks = hooks))
        mockMvc.delete("/api/v1/posts/$deletedId") { users.bearer(this, authorId) }.andExpect { status { isNoContent() } }

        listOf("", "hook=COMFORT&hook=CUTENESS").forEach { query ->
            assertPage(getPage(query), listOf(keptId), page = 1, totalPages = 1, totalCount = 1)
        }
    }

    @Test
    fun `잘못된 쿼리는 400으로 응답한다`() {
        val invalidPages = listOf("page=0", "page=-1", "page=abc", "page=1.5", "page=2147483648")
        val invalidQueries = listOf("size=0", "size=51", "size=abc", "category=LOVE", "category=hobby", "hook=LOVE", "hook=COMFORT&hook=LOVE")
        (invalidPages + invalidQueries).forEach { query ->
            mockMvc.get("/api/v1/posts?$query").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `page와 size를 빼면 첫 페이지를 20개까지 준다`() {
        val postIds = createPostIds(21).reversed()

        assertPage(getPage(""), postIds.take(20), page = 1, totalPages = 2, totalCount = 21)
    }

    @Test
    fun `글 세기와 목록 조회가 오래 걸리면 끝까지 기다리지 않고 멈춘다`() {
        val dataSource = assertNotNull(jdbcTemplate.dataSource)
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            connection.createStatement().use { it.execute("lock table posts in access exclusive mode") }
            try {
                assertTimeoutPreemptively(Duration.ofSeconds(20)) {
                    assertFailsWith<QueryTimeoutException> { postRepository.countPosts(null, emptySet(), 0) }
                    assertFailsWith<QueryTimeoutException> { postRepository.findPage(null, emptySet(), 0, PageRequest.of(0, 1)) }
                }
            } finally {
                connection.rollback()
            }
        }
    }

    private fun assertPage(body: String, ids: List<Long>, page: Int, totalPages: Int, totalCount: Int) {
        assertEquals(ids, ids(body))
        assertEquals(page, JsonPath.read(body, "$.page"))
        assertEquals(totalPages, JsonPath.read(body, "$.totalPages"))
        assertEquals(totalCount, JsonPath.read(body, "$.totalCount"))
    }

    private fun getPage(query: String): String =
        mockMvc.get("/api/v1/posts?$query").andExpect { status { isOk() } }.andReturn().response.contentAsString

    // 한 사람이 1시간에 올릴 수 있는 수를 넘지 않게 글마다 새 사람이 씁니다.
    private fun createPostIds(count: Int): List<Long> = List(count) { createPostId(users.newAuthorId(), postBody()) }

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun createPostId(authorId: Long, body: String): Long {
        val response = users.createPost(authorId, body).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
