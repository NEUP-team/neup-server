package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class DeletePostTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider,
    @Autowired private val jdbcTemplate: JdbcTemplate
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내 글을 지우면 204로 응답하고 상세는 쓴 사람에게도 404다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        deletePost(postId, authorId).andExpect {
            status { isNoContent() }
            content { string("") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `지운 글은 구경하기와 나의 최애들 목록과 숫자에서 빠진다`() {
        val authorId = users.newAuthorId()
        val keptId = createPostId(authorId)
        val postId = createPostId(authorId)
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, users.newAuthorId()) }
        mockMvc.post("/api/v1/posts/$keptId/thanks") { users.bearer(this, users.newAuthorId()) }

        deletePost(postId, authorId).andExpect { status { isNoContent() } }

        val feed = mockMvc.get("/api/v1/posts?size=50").andReturn().response.contentAsString
        val feedIds = JsonPath.read<List<Number>>(feed, "$.items[*].id").map { it.toLong() }
        assert(postId !in feedIds)
        assert(keptId in feedIds)
        mockMvc.get("/api/v1/posts?category=HOBBY&hook=COMFORT&size=50").andExpect {
            jsonPath("$.items[?(@.id == $postId)]") { isEmpty() }
        }
        mockMvc.get("/api/v1/users/me/posts") { users.bearer(this, authorId) }.andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(keptId) }
        }
        mockMvc.get("/api/v1/users/me/stats") { users.bearer(this, authorId) }.andExpect {
            jsonPath("$.postCount") { value(1) }
            jsonPath("$.thanksCount") { value(1) }
        }
    }

    @Test
    fun `지운 글은 담아 둔 목록과 담아 둔 수에서 빠지고 담은 기록은 남는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, readerId) }

        deletePost(postId, authorId).andExpect { status { isNoContent() } }

        mockMvc.get("/api/v1/users/me/bookmarks") { users.bearer(this, readerId) }.andExpect {
            jsonPath("$.items.length()") { value(0) }
        }
        mockMvc.get("/api/v1/users/me/stats") { users.bearer(this, readerId) }.andExpect {
            jsonPath("$.bookmarkCount") { value(0) }
        }
        assertEquals(1, countRows("post_bookmarks", postId))
    }

    @Test
    fun `지운 글의 새 소식은 목록과 안 본 수에서 빠지고 읽음 처리는 404다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val keptId = createPostId(authorId)
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }
        writeComment(postId, readerId)
        mockMvc.post("/api/v1/posts/$keptId/thanks") { users.bearer(this, readerId) }
        val reactions = mockMvc.get("/api/v1/users/me/reactions") { users.bearer(this, authorId) }
            .andReturn().response.contentAsString
        val deletedReactionId = JsonPath.read<List<Number>>(reactions, "$.items[?(@.postId == $postId)].id")
            .first().toLong()

        deletePost(postId, authorId).andExpect { status { isNoContent() } }

        mockMvc.get("/api/v1/users/me/reactions") { users.bearer(this, authorId) }.andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].postId") { value(keptId) }
        }
        mockMvc.get("/api/v1/users/me/reactions/unseen-count") { users.bearer(this, authorId) }.andExpect {
            jsonPath("$.count") { value(1) }
        }
        mockMvc.post("/api/v1/users/me/reactions/$deletedReactionId/read") { users.bearer(this, authorId) }
            .andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("REACTION_NOT_FOUND") }
            }
        assertEquals(2, countRows("reactions", postId))
    }

    @Test
    fun `지운 글에는 덕분에 빠졌어요, 댓글, 담아 두기, 고치기를 할 수 없고 기록은 남는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }
        val commentBody = writeComment(postId, readerId).andReturn().response.contentAsString
        val commentId = JsonPath.read<Number>(commentBody, "$.id").toLong()

        deletePost(postId, authorId).andExpect { status { isNoContent() } }

        val otherId = users.newAuthorId()
        val notFoundRequests = listOf(
            mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, otherId) },
            mockMvc.delete("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) },
            mockMvc.get("/api/v1/posts/$postId/comments"),
            writeComment(postId, otherId),
            mockMvc.delete("/api/v1/posts/$postId/comments/$commentId") { users.bearer(this, readerId) },
            mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, otherId) },
            mockMvc.put("/api/v1/posts/$postId") {
                users.bearer(this, authorId)
                contentType = MediaType.APPLICATION_JSON
                content = postBody()
            }
        )
        notFoundRequests.forEach { request ->
            request.andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("POST_NOT_FOUND") }
            }
        }
        assertEquals(1, countRows("post_thanks", postId))
        assertEquals(1, countRows("post_comments", postId))
        assertEquals(1, countRows("posts", postId, "id"))
    }

    @Test
    fun `이미 지운 글을 다시 지우면 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        deletePost(postId, authorId)

        deletePost(postId, authorId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `남의 글은 지울 수 없고 403으로 응답하며 글은 그대로다`() {
        val postId = createPostId(users.newAuthorId())

        deletePost(postId, users.newAuthorId()).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("FORBIDDEN") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect { status { isOk() } }
    }

    @Test
    fun `없는 글은 404, 숫자가 아닌 번호는 400으로 응답한다`() {
        val authorId = users.newAuthorId()

        deletePost(Long.MAX_VALUE, authorId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        mockMvc.delete("/api/v1/posts/abc") { users.bearer(this, authorId) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `로그인 없음, 위조 토큰, 없는 사용자의 토큰이면 401로 응답하고 글은 그대로다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.delete("/api/v1/posts/$postId").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.delete("/api/v1/posts/$postId") { header("Authorization", "Bearer forged.token.value") }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        deletePost(postId, Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect { status { isOk() } }
    }

    @Test
    fun `고치기와 지우기를 합쳐 1분에 11번째면 429로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val postIds = List(5) { createPostId(authorId) }
        repeat(5) {
            mockMvc.put("/api/v1/posts/$postId") {
                users.bearer(this, authorId)
                contentType = MediaType.APPLICATION_JSON
                content = postBody()
            }.andExpect { status { isOk() } }
        }
        postIds.forEach { id -> deletePost(id, authorId).andExpect { status { isNoContent() } } }

        deletePost(postId, authorId).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect { status { isOk() } }
    }

    @Test
    fun `글을 지워도 1시간 올리기 한도는 줄지 않는다`() {
        val authorId = users.newAuthorId()
        val postIds = List(10) { createPostId(authorId) }
        postIds.take(5).forEach { id -> deletePost(id, authorId) }

        users.createPost(authorId).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
    }

    @Test
    fun `같은 글을 동시에 지워도 한 번만 성공한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val executor = Executors.newFixedThreadPool(5)
        val tasks = List(5) { Callable { deletePost(postId, authorId).andReturn().response.status } }

        val statuses = executor.invokeAll(tasks).map { it.get() }
        executor.shutdown()

        assertEquals(1, statuses.count { it == 204 })
        assertEquals(4, statuses.count { it == 404 })
    }

    private fun deletePost(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, userId) }

    private fun writeComment(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"content":"좋아요"}"""
        }

    private fun countRows(table: String, postId: Long, column: String = "post_id"): Int =
        jdbcTemplate.queryForObject("select count(*) from $table where $column = ?", Int::class.java, postId) ?: 0

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
