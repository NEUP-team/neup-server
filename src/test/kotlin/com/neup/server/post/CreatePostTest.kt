package com.neup.server.post

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.guide
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class CreatePostTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val userRepository: UserRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider,
    @Autowired private val postRepository: PostRepository
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `소개 글을 올리면 201과 앞뒤 공백을 지운 글 상세를 돌려준다`() {
        val authorId = users.newAuthorId()

        users.createPost(authorId).andExpect {
            status { isCreated() }
            header { string("Location", org.hamcrest.Matchers.matchesPattern("/api/v1/posts/\\d+")) }
            jsonPath("$.author.id") { value(authorId) }
            jsonPath("$.subjectName") { value("뜨개질") }
            jsonPath("$.category") { value("HOBBY") }
            jsonPath("$.reason") { value("실 한 타래가 목도리가 되는 걸 보면\n멈출 수가 없어요.") }
            jsonPath("$.hooks[0]") { value("HANDMADE_JOY") }
            jsonPath("$.hooks[1]") { value("COMFORT") }
            jsonPath("$.guides[0].order") { value(1) }
            jsonPath("$.guides[0].kind") { value("VIDEO") }
            jsonPath("$.guides[1].order") { value(2) }
            jsonPath("$.guides[1].url") { value("http://example.com/yarn") }
            jsonPath("$.nextStep") { value("동네 뜨개 모임에 가 보기") }
            jsonPath("$.thanksCount") { value(0) }
            jsonPath("$.isThanked") { value(false) }
            jsonPath("$.isBookmarked") { value(false) }
            jsonPath("$.isMine") { value(true) }
            jsonPath("$.createdAt") { exists() }
        }
    }

    @Test
    fun `선택 칸을 빼고 올리면 빈 목록과 null로 저장한다`() {
        val body = """{"subjectName":"러닝","category":"HOBBY","reason":"기록이 남아요."}"""

        users.createPost(users.newAuthorId(), body).andExpect {
            status { isCreated() }
            jsonPath("$.guides.length()") { value(0) }
            jsonPath("$.hooks.length()") { value(0) }
            jsonPath("$.nextStep") { value(null) }
        }
    }

    @Test
    fun `공백뿐인 다음 한 걸음은 null로 저장한다`() {
        users.createPost(users.newAuthorId(), postBody(nextStep = "\"   \"")).andExpect {
            status { isCreated() }
            jsonPath("$.nextStep") { value(null) }
        }
    }

    @Test
    fun `로그인 없이 올리면 401로 응답한다`() {
        mockMvc.post("/api/v1/posts") {
            contentType = MediaType.APPLICATION_JSON
            content = PostTestUsers.VALID_POST
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `닉네임을 정하지 않은 사람이 올리면 403으로 응답한다`() {
        users.createPost(users.newUserIdWithoutNickname(userRepository)).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("NICKNAME_REQUIRED") }
        }
    }

    @Test
    fun `없는 사용자의 토큰으로 올리면 401로 응답한다`() {
        users.createPost(Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `입력 제한을 어기면 400으로 응답하고 저장하지 않는다`() {
        val authorId = users.newAuthorId()
        val invalidBodies = listOf(
            postBody(subjectName = ""),
            postBody(subjectName = "   "),
            postBody(subjectName = "가".repeat(31)),
            postBody(subjectName = "뜨개\\n질"),
            postBody(subjectName = "뜨개\\u202E질"),
            postBody(category = "null"),
            postBody(category = "\"UNKNOWN\""),
            postBody(category = "\"hobby\""),
            postBody(reason = ""),
            postBody(reason = "가".repeat(201)),
            postBody(reason = "이유\\u0000"),
            postBody(guides = "[${guide()},${guide()},${guide()},${guide()}]"),
            postBody(guides = "[null]"),
            postBody(guides = "[${guide(kind = "AUDIO")}]"),
            postBody(guides = "[${guide(title = "")}]"),
            postBody(guides = "[${guide(title = "가".repeat(41))}]"),
            postBody(guides = "[${guide(url = "")}]"),
            postBody(guides = "[${guide(url = "javascript:alert(1)")}]"),
            postBody(guides = "[${guide(url = "example.com")}]"),
            postBody(guides = "[${guide(url = "ftp://example.com")}]"),
            postBody(guides = "[${guide(url = "https://google.com@evil.example")}]"),
            postBody(guides = "[${guide(url = "https://exa mple.com")}]"),
            postBody(guides = "[${guide(url = "https://" + "a".repeat(1993))}]"),
            postBody(guides = "null"),
            postBody(nextStep = "\"${"가".repeat(61)}\""),
            postBody(hooks = "[\"GROWTH_STORY\",\"COMFORT\",\"CUTENESS\",\"WORLDVIEW\"]"),
            postBody(hooks = "[\"LOVE\"]"),
            postBody(hooks = "[null]"),
            """{"category":"HOBBY","reason":"이유"}""",
            "not json"
        )
        val countBefore = postRepository.count()

        invalidBodies.forEach { body ->
            users.createPost(authorId, body).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
        assertEquals(countBefore, postRepository.count())
    }

    @Test
    fun `글자 수 상한과 같은 길이는 받는다`() {
        val body = postBody(
            subjectName = "가".repeat(30),
            reason = "가".repeat(200),
            guides = "[${guide(title = "가".repeat(40), url = "https://" + "a".repeat(1992))}]",
            nextStep = "\"${"가".repeat(60)}\"",
            hooks = "[\"GROWTH_STORY\",\"COMFORT\",\"COMFORT\",\"CUTENESS\"]"
        )

        users.createPost(users.newAuthorId(), body).andExpect {
            status { isCreated() }
            jsonPath("$.hooks.length()") { value(3) }
        }
    }

    @Test
    fun `한 사람이 1시간에 10개를 넘겨 올리면 429로 응답한다`() {
        val authorId = users.newAuthorId()
        repeat(10) {
            users.createPost(authorId).andExpect { status { isCreated() } }
        }

        users.createPost(authorId).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
        users.createPost(users.newAuthorId()).andExpect { status { isCreated() } }
    }

    @Test
    fun `같은 사람이 동시에 보내도 1시간 한도를 넘지 않는다`() {
        val authorId = users.newAuthorId()
        val executor = Executors.newFixedThreadPool(8)
        val tasks = List(20) {
            Callable { users.createPost(authorId).andReturn().response.status }
        }

        val statuses = executor.invokeAll(tasks).map { it.get() }
        executor.shutdown()

        assertEquals(10, statuses.count { it == 201 })
        assertEquals(10, statuses.count { it == 429 })
    }
}
