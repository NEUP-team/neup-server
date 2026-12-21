package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.post.PostTestUsers.Companion.starter
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class EditPostTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내 글을 고치면 200과 고친 뒤 글 상세를 돌려주고 상세에도 반영된다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val body = postBody(
            subjectName = "  코바늘  ",
            category = "\"GOODS\"",
            reason = "  고친 이유\\n둘째 줄  ",
            starters = "[${starter(kind = "PHOTO", title = " 새 자료 ", url = "https://example.com/new")}]",
            nextStep = "\"  공방 가 보기  \"",
            hooks = "[\"CUTENESS\"]"
        )

        editPost(postId, authorId, body).andExpect {
            status { isOk() }
            jsonPath("$.id") { value(postId) }
            jsonPath("$.author.id") { value(authorId) }
            jsonPath("$.subjectName") { value("코바늘") }
            jsonPath("$.category") { value("GOODS") }
            jsonPath("$.reason") { value("고친 이유\n둘째 줄") }
            jsonPath("$.starters.length()") { value(1) }
            jsonPath("$.starters[0].order") { value(1) }
            jsonPath("$.starters[0].kind") { value("PHOTO") }
            jsonPath("$.starters[0].title") { value("새 자료") }
            jsonPath("$.nextStep") { value("공방 가 보기") }
            jsonPath("$.hooks.length()") { value(1) }
            jsonPath("$.hooks[0]") { value("CUTENESS") }
            jsonPath("$.isMine") { value(true) }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.subjectName") { value("코바늘") }
            jsonPath("$.starters.length()") { value(1) }
            jsonPath("$.hooks[0]") { value("CUTENESS") }
        }
    }

    @Test
    fun `보내지 않은 선택 필드는 비우고 공백뿐인 다음 한 걸음은 null이 된다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)

        editPost(postId, authorId, postBody(nextStep = "\"   \"")).andExpect {
            status { isOk() }
            jsonPath("$.starters.length()") { value(0) }
            jsonPath("$.hooks.length()") { value(0) }
            jsonPath("$.nextStep") { value(null) }
        }
        editPost(postId, authorId, """{"subjectName":"뜨개질","category":"HOBBY","reason":"이유"}""").andExpect {
            status { isOk() }
            jsonPath("$.starters.length()") { value(0) }
            jsonPath("$.nextStep") { value(null) }
        }
    }

    @Test
    fun `고쳐도 덕분에 빠졌어요 수와 댓글 수와 작성 시각과 목록 순서는 그대로다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val laterPostId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }
        mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, readerId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"content":"좋아요"}"""
        }
        val before = mockMvc.get("/api/v1/posts/$postId").andReturn().response.contentAsString
        val createdAt = JsonPath.read<String>(before, "$.createdAt")

        editPost(postId, authorId, postBody(subjectName = "새 이름")).andExpect {
            status { isOk() }
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.commentCount") { value(1) }
            jsonPath("$.createdAt") { value(createdAt) }
        }
        mockMvc.get("/api/v1/posts/$postId") { users.bearer(this, readerId) }.andExpect {
            jsonPath("$.isThanked") { value(true) }
        }
        val page = mockMvc.get("/api/v1/posts?size=50").andReturn().response.contentAsString
        val ids = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }
        assert(ids.indexOf(laterPostId) < ids.indexOf(postId))
    }

    @Test
    fun `남의 글은 고칠 수 없고 403으로 응답하며 글은 그대로다`() {
        val postId = createPostId(users.newAuthorId())

        editPost(postId, users.newAuthorId(), postBody(subjectName = "가로채기")).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("FORBIDDEN") }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.subjectName") { value("뜨개질") }
            jsonPath("$.starters.length()") { value(2) }
        }
    }

    @Test
    fun `없는 글은 404, 숫자가 아닌 번호는 400으로 응답한다`() {
        val authorId = users.newAuthorId()

        editPost(Long.MAX_VALUE, authorId, postBody()).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
        mockMvc.put("/api/v1/posts/abc") {
            users.bearer(this, authorId)
            contentType = MediaType.APPLICATION_JSON
            content = postBody()
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `입력 제한을 어기면 400으로 응답하고 글은 그대로다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val tooManyStarters = "[${List(4) { starter() }.joinToString(",")}]"
        val invalidBodies = listOf(
            postBody(subjectName = "   "),
            postBody(subjectName = "가".repeat(31)),
            postBody(category = "\"UNKNOWN\""),
            postBody(reason = "가".repeat(201)),
            postBody(reason = "방향\u202E바꾸기"),
            postBody(starters = tooManyStarters),
            postBody(starters = "[${starter(url = "javascript:alert(1)")}]"),
            postBody(starters = "[${starter(url = "https://user@example.com")}]"),
            postBody(nextStep = "\"${"가".repeat(61)}\""),
            postBody(hooks = "[\"CUTENESS\",\"COMFORT\",\"WORLDVIEW\",\"RELATIONSHIP\"]"),
            """{"category":"HOBBY","reason":"이유"}""",
            "not json"
        )

        invalidBodies.forEach { body ->
            editPost(postId, authorId, body).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.subjectName") { value("뜨개질") }
            jsonPath("$.starters.length()") { value(2) }
        }
    }

    @Test
    fun `로그인 없음, 위조 토큰, 없는 사용자의 토큰이면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.put("/api/v1/posts/$postId") {
            contentType = MediaType.APPLICATION_JSON
            content = postBody()
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.put("/api/v1/posts/$postId") {
            header("Authorization", "Bearer forged.token.value")
            contentType = MediaType.APPLICATION_JSON
            content = postBody()
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        editPost(postId, Long.MAX_VALUE, postBody()).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `한 사람이 1분에 11번째로 고치면 429로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        repeat(10) {
            editPost(postId, authorId, postBody()).andExpect { status { isOk() } }
        }

        editPost(postId, authorId, postBody()).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
        val otherAuthorId = users.newAuthorId()
        editPost(createPostId(otherAuthorId), otherAuthorId, postBody()).andExpect { status { isOk() } }
    }

    @Test
    fun `같은 글을 동시에 고쳐도 입문 자료가 한 요청의 값으로만 남는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val executor = Executors.newFixedThreadPool(5)
        val tasks = List(5) { index ->
            val starters = List(index % 3 + 1) { starter(title = "자료$index") }.joinToString(",")
            Callable { editPost(postId, authorId, postBody(starters = "[$starters]")).andReturn().response.status }
        }

        val statuses = executor.invokeAll(tasks).map { it.get() }
        executor.shutdown()

        assertEquals(List(5) { 200 }, statuses)
        val detail = mockMvc.get("/api/v1/posts/$postId").andReturn().response.contentAsString
        val titles = JsonPath.read<List<String>>(detail, "$.starters[*].title")
        val orders = JsonPath.read<List<Int>>(detail, "$.starters[*].order")
        assertEquals(1, titles.toSet().size)
        assertEquals(List(titles.size) { it + 1 }, orders)
    }

    private fun editPost(postId: Long, userId: Long, body: String): ResultActionsDsl =
        mockMvc.put("/api/v1/posts/$postId") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
