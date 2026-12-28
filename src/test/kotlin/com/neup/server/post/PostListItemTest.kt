package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.guide
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import jakarta.persistence.EntityManagerFactory
import org.hibernate.SessionFactory
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class PostListItemTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val entityManagerFactory: EntityManagerFactory,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    // 다른 테스트가 남긴 글이 목록에 섞이지 않게 비웁니다.
    @BeforeEach
    fun clearPosts() {
        jdbcTemplate.update("delete from posts")
    }

    @Test
    fun `남의 글이 나오는 모든 목록에서 내 반응과 댓글 수가 글 상세와 같다`() {
        val viewerId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val basePostId = createPostId(users.newAuthorId())
        val untouchedId = createPostId(authorId)
        val thankedId = createPostId(authorId)
        val bookmarkedId = createPostId(authorId)
        react(thankedId, "thanks", viewerId)
        react(bookmarkedId, "bookmarks", viewerId)
        repeat(2) { comment(thankedId, viewerId) }

        val expected = mapOf(
            untouchedId to Triple(false, false, 0),
            thankedId to Triple(true, false, 2),
            bookmarkedId to Triple(false, true, 0)
        )
        expected.forEach { (postId, state) -> assertEquals(state, stateOf(getBody("/api/v1/posts/$postId", viewerId), "$")) }
        val paths = listOf("/api/v1/posts", "/api/v1/posts/$basePostId/related-posts", "/api/v1/users/$authorId/posts")
        paths.forEach { path -> assertEquals(expected, statesOf(getBody(path, viewerId)) - basePostId, path) }
        val bookmarks = statesOf(getBody("/api/v1/users/me/bookmarks", viewerId))
        assertEquals(expected.filterKeys { it == bookmarkedId }, bookmarks)
    }

    @Test
    fun `로그인하지 않았거나 다른 사람이 보면 남이 누른 표시가 보이지 않는다`() {
        val authorId = users.newAuthorId()
        val reactorId = users.newAuthorId()
        val basePostId = createPostId(users.newAuthorId())
        val postId = createPostId(authorId)
        react(postId, "thanks", reactorId)
        react(postId, "bookmarks", reactorId)

        val paths = listOf("/api/v1/posts", "/api/v1/posts/$basePostId/related-posts", "/api/v1/users/$authorId/posts")
        listOf(null, users.newUserId()).forEach { viewerId ->
            paths.forEach { path ->
                assertEquals(Triple(false, false, 0), statesOf(getBody(path, viewerId))[postId], path)
            }
        }
        val myPosts = getBody("/api/v1/users/me/posts", authorId)
        assertEquals(mapOf(postId to Triple(false, false, 0)), statesOf(myPosts))
        assertEquals(1, JsonPath.read(myPosts, "$.items[0].thanksCount"))
    }

    @Test
    fun `취소하고 풀면 목록에서도 false로 돌아온다`() {
        val viewerId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        listOf("thanks", "bookmarks").forEach { kind ->
            react(postId, kind, viewerId)
            mockMvc.delete("/api/v1/posts/$postId/$kind") { users.bearer(this, viewerId) }.andExpect { status { isOk() } }
        }

        assertEquals(mapOf(postId to Triple(false, false, 0)), statesOf(getBody("/api/v1/posts", viewerId)))
    }

    @Test
    fun `videoUrl은 순서가 가장 앞인 유튜브 영상 입문 자료다`() {
        val guides = listOf(
            guide(kind = "LINK", url = "https://youtu.be/linkLINK000"),
            guide(kind = "VIDEO", url = "https://vimeo.com/12345"),
            guide(kind = "VIDEO", url = "https://youtu.be/xa0nTVffjYs?t=30")
        )
        val authorId = users.newAuthorId()
        createPostId(authorId, guides.joinToString(",", "[", "]"))
        val twoVideos = listOf(
            guide(kind = "VIDEO", url = "https://www.youtube.com/watch?v=firstVIDEO1"),
            guide(kind = "VIDEO", url = "https://www.youtube.com/watch?v=secondVIDEO")
        )
        createPostId(authorId, twoVideos.joinToString(",", "[", "]"))

        listOf("/api/v1/posts" to null, "/api/v1/users/me/posts" to authorId).forEach { (path, viewerId) ->
            val videoUrls = JsonPath.read<List<String?>>(getBody(path, viewerId), "$.items[*].videoUrl")
            val expected = listOf("firstVIDEO1", "xa0nTVffjYs").map { "https://www.youtube.com/watch?v=$it" }
            assertEquals(expected, videoUrls, path)
        }
    }

    @Test
    fun `사진과 링크, 유튜브가 아닌 영상의 주소는 목록에 나가지 않는다`() {
        val guides = listOf(
            guide(kind = "PHOTO", url = "https://tracker.example/photo.png"),
            guide(kind = "LINK", url = "https://tracker.example/link"),
            guide(kind = "VIDEO", url = "https://youtube.com.tracker.example/watch?v=xa0nTVffjYs")
        )
        createPostId(users.newAuthorId(), guides.joinToString(",", "[", "]"))

        val body = getBody("/api/v1/posts", null)
        assertNull(JsonPath.read<String?>(body, "$.items[0].videoUrl"))
        assertFalse(body.contains("tracker.example"))
    }

    @Test
    fun `글이 늘어도 목록의 조회 수는 늘지 않는다`() {
        val viewerId = users.newAuthorId()
        val basePostId = createPostId(users.newAuthorId())
        val authorId = users.newAuthorId()
        val guides = "[${guide(kind = "VIDEO", url = "https://youtu.be/xa0nTVffjYs")}]"
        val paths = listOf(
            "/api/v1/posts" to viewerId,
            "/api/v1/posts/$basePostId/related-posts" to viewerId,
            "/api/v1/users/$authorId/posts" to viewerId,
            "/api/v1/users/me/posts" to authorId,
            "/api/v1/users/me/bookmarks" to viewerId
        )
        react(createPostId(authorId, guides), "bookmarks", viewerId)
        val countsOfOne = paths.map { (path, userId) -> countStatements(path, userId) }
        repeat(4) { react(createPostId(authorId, guides), "bookmarks", viewerId) }

        assertEquals(countsOfOne, paths.map { (path, userId) -> countStatements(path, userId) })
    }

    @Test
    fun `위조한 토큰으로 목록을 보면 401로 응답한다`() {
        val authorId = users.newAuthorId()
        createPostId(authorId)

        listOf("/api/v1/posts", "/api/v1/users/$authorId/posts").forEach { path ->
            mockMvc.get(path) { header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value") }.andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("UNAUTHORIZED") }
            }
        }
    }

    private fun countStatements(path: String, viewerId: Long): Long {
        val statistics = entityManagerFactory.unwrap(SessionFactory::class.java).statistics
        statistics.isStatisticsEnabled = true
        try {
            statistics.clear()
            getBody(path, viewerId)
            return statistics.prepareStatementCount
        } finally {
            statistics.isStatisticsEnabled = false
        }
    }

    private fun statesOf(page: String): Map<Long, Triple<Boolean, Boolean, Int>> {
        val ids = JsonPath.read<List<Number>>(page, "$.items[*].id")
        return ids.withIndex().associate { (index, id) -> id.toLong() to stateOf(page, "$.items[$index]") }
    }

    private fun stateOf(body: String, path: String): Triple<Boolean, Boolean, Int> =
        Triple(
            JsonPath.read(body, "$path.isThanked"),
            JsonPath.read(body, "$path.isBookmarked"),
            JsonPath.read(body, "$path.commentCount")
        )

    private fun getBody(path: String, viewerId: Long?): String =
        mockMvc.get(path) { if (viewerId != null) users.bearer(this, viewerId) }
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsString

    private fun react(postId: Long, kind: String, userId: Long) {
        mockMvc.post("/api/v1/posts/$postId/$kind") { users.bearer(this, userId) }.andExpect { status { isOk() } }
    }

    private fun comment(postId: Long, userId: Long) {
        mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"content":"댓글"}"""
        }.andExpect { status { isCreated() } }
    }

    private fun createPostId(authorId: Long, guides: String = "[]"): Long {
        val body = postBody(guides = guides, hooks = "[\"COMFORT\"]")
        val response = users.createPost(authorId, body).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
