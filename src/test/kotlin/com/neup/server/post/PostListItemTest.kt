package com.neup.server.post

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.guide
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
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
import org.springframework.test.web.servlet.put
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class PostListItemTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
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
        val thanks = statesOf(getBody("/api/v1/users/me/thanks", viewerId))
        assertEquals(expected.filterKeys { it == thankedId }, thanks)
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
    fun `firstGuide는 유튜브 영상 중 가장 앞의 자료이고 순서까지 글 상세와 같다`() {
        val authorId = users.newAuthorId()
        val youtube = guide(kind = "VIDEO", title = "유튜브", url = "https://youtu.be/xa0nTVffjYs?t=30")
        val otherVideo = guide(kind = "VIDEO", title = "다른 영상", url = "https://example.com/video.mp4")
        val photo = guide(kind = "PHOTO", title = "사진", url = "https://example.com/photo.png")
        val link = guide(kind = "LINK", title = "링크", url = "https://youtu.be/xa0nTVffjYs")
        val guidesToOrder = listOf(
            listOf(youtube, photo, link) to 1,
            listOf(photo, youtube) to 2,
            listOf(link, youtube, photo) to 2,
            listOf(link, otherVideo, youtube) to 3
        )
        val postIds = guidesToOrder.map { (guides, _) -> createPostId(authorId, guides.joinToString(",", "[", "]")) }

        val expected = guidesToOrder.zip(postIds).reversed().map { (guides, postId) ->
            val index = guides.second - 1
            JsonPath.read<Map<String, Any>>(getBody("/api/v1/posts/$postId", null), "$.guides[$index]")
        }
        assertEquals(listOf(3, 2, 2, 1), expected.map { it["order"] })
        listOf("/api/v1/posts" to null, "/api/v1/users/me/posts" to authorId).forEach { (path, viewerId) ->
            assertEquals(expected, JsonPath.read(getBody(path, viewerId), "$.items[*].firstGuide"), path)
        }
    }

    @Test
    fun `사진이나 유튜브가 아닌 영상만 있으면 firstGuide는 null이고 사진은 글 상세에만 나온다`() {
        val authorId = users.newAuthorId()
        val otherVideo = guide(kind = "VIDEO", url = "https://example.com/video.mp4")
        val photoUrl = "https://example.com/photo.png"
        createPostId(authorId)
        createPostId(authorId, "[${guide()},$otherVideo]")
        val photoPostId = createPostId(authorId, "[${guide(kind = "PHOTO", url = photoUrl)}]")

        listOf("/api/v1/posts" to null, "/api/v1/users/me/posts" to authorId).forEach { (path, viewerId) ->
            val firstGuides = JsonPath.read<List<Any?>>(getBody(path, viewerId), "$.items[*].firstGuide")
            assertEquals(listOf(null, null, null), firstGuides, path)
        }
        assertEquals(photoUrl, JsonPath.read(getBody("/api/v1/posts/$photoPostId", null), "$.guides[0].url"))
    }

    @Test
    fun `입문 자료를 고치면 firstGuide도 바뀐다`() {
        val authorId = users.newAuthorId()
        val videoUrl = "https://youtu.be/xa0nTVffjYs"
        val before = guide(kind = "VIDEO", title = "처음", url = videoUrl)
        val postId = createPostId(authorId, "[$before]")
        mockMvc.put("/api/v1/posts/$postId") {
            users.bearer(this, authorId)
            contentType = MediaType.APPLICATION_JSON
            content = postBody(guides = "[${guide(kind = "VIDEO", title = "바꾼 것", url = videoUrl)},$before]")
        }.andExpect { status { isOk() } }

        assertEquals("바꾼 것", JsonPath.read(getBody("/api/v1/posts", null), "$.items[0].firstGuide.title"))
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
            "/api/v1/users/me/bookmarks" to viewerId,
            "/api/v1/users/me/thanks" to viewerId,
            "/api/v1/users/me/comments" to viewerId
        )
        reactAll(createPostId(authorId, guides), viewerId)
        val countsOfOne = paths.map { (path, userId) -> countStatements(path, userId) }
        repeat(4) { reactAll(createPostId(authorId, guides), viewerId) }
        reactAll(createPostId(users.newAuthorId(), guides), viewerId)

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

    private fun reactAll(postId: Long, userId: Long) {
        listOf("thanks", "bookmarks").forEach { kind -> react(postId, kind, userId) }
        comment(postId, userId)
    }

    private fun countStatements(path: String, viewerId: Long): Int {
        val logger = LoggerFactory.getLogger("org.hibernate.SQL") as Logger
        val previousLevel = logger.level
        val appender = ListAppender<ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)
        logger.level = Level.DEBUG
        try {
            getBody(path, viewerId)
        } finally {
            logger.level = previousLevel
            logger.detachAppender(appender)
        }
        val statements = appender.list.filter { it.threadName == Thread.currentThread().name }.map { it.formattedMessage }
        assertTrue(statements.isNotEmpty())
        // 차단 목록은 정한 간격마다 요청 하나가 다시 읽으므로 목록 조회와 상관없이 끼어듭니다.
        return statements.count { !it.contains("request_blocks") }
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
