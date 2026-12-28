package com.neup.server.comment

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetCommentsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `로그인 없이 오래된 순으로 보고 isMine은 모두 false다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        val readerId = users.newAuthorId()
        val firstId = createCommentId(postId, readerId, "첫 댓글")
        val secondId = createCommentId(postId, authorId, "고마워요")

        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(2) }
            jsonPath("$.items[0].id") { value(firstId) }
            jsonPath("$.items[0].content") { value("첫 댓글") }
            jsonPath("$.items[0].author.id") { value(readerId) }
            jsonPath("$.items[0].isPostAuthor") { value(false) }
            jsonPath("$.items[0].isMine") { value(false) }
            jsonPath("$.items[1].id") { value(secondId) }
            jsonPath("$.items[1].isPostAuthor") { value(true) }
            jsonPath("$.items[1].isMine") { value(false) }
            jsonPath("$.nextCursor") { doesNotExist() }
        }
    }

    @Test
    fun `로그인한 사람에게는 자기 댓글만 isMine이 true다`() {
        val postId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val otherId = users.newAuthorId()
        createCommentId(postId, readerId)
        createCommentId(postId, otherId)

        mockMvc.get("/api/v1/posts/$postId/comments") { users.bearer(this, readerId) }.andExpect {
            status { isOk() }
            jsonPath("$.items[0].isMine") { value(true) }
            jsonPath("$.items[1].isMine") { value(false) }
        }
    }

    @Test
    fun `덕분에 빠졌어요를 보낸 사람의 댓글만 hasSentThanks가 true이고 취소하면 false가 된다`() {
        val postId = createPostId(users.newAuthorId())
        val thankedReaderId = users.newAuthorId()
        val otherReaderId = users.newAuthorId()
        createCommentId(postId, thankedReaderId)
        createCommentId(postId, otherReaderId)
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, thankedReaderId) }

        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items[0].hasSentThanks") { value(true) }
            jsonPath("$.items[1].hasSentThanks") { value(false) }
        }
        mockMvc.delete("/api/v1/posts/$postId/thanks") { users.bearer(this, thankedReaderId) }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items[0].hasSentThanks") { value(false) }
        }
    }

    @Test
    fun `커서로 다음 페이지를 이어 받고 다른 글의 댓글은 섞이지 않는다`() {
        val postId = createPostId(users.newAuthorId())
        val otherPostId = createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val ids = List(3) { index -> createCommentId(postId, readerId, "댓글 $index") }
        createCommentId(otherPostId, readerId)

        val firstBody = mockMvc.get("/api/v1/posts/$postId/comments?size=2").andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(2) }
            jsonPath("$.items[0].id") { value(ids[0]) }
            jsonPath("$.items[1].id") { value(ids[1]) }
            jsonPath("$.nextCursor") { value(ids[1].toString()) }
        }.andReturn().response.contentAsString
        val nextCursor = JsonPath.read<String>(firstBody, "$.nextCursor")

        // 남은 것이 없는데 다음 페이지가 있다고 알리지 않습니다.
        mockMvc.get("/api/v1/posts/$postId/comments?size=3").andExpect {
            jsonPath("$.items.length()") { value(3) }
            jsonPath("$.nextCursor") { doesNotExist() }
        }
        mockMvc.get("/api/v1/posts/$postId/comments?size=2&cursor=$nextCursor").andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(ids[2]) }
            jsonPath("$.nextCursor") { doesNotExist() }
        }
    }

    @Test
    fun `댓글이 없으면 빈 목록이다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(0) }
            jsonPath("$.nextCursor") { doesNotExist() }
        }
    }

    @Test
    fun `잘못된 커서·크기·글 번호는 400으로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        listOf(
            "/api/v1/posts/$postId/comments?cursor=abc",
            "/api/v1/posts/$postId/comments?cursor=0",
            "/api/v1/posts/$postId/comments?cursor=-1",
            "/api/v1/posts/$postId/comments?size=0",
            "/api/v1/posts/$postId/comments?size=51",
            "/api/v1/posts/abc/comments"
        ).forEach { url ->
            mockMvc.get(url).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `없는 글이면 404로 응답한다`() {
        mockMvc.get("/api/v1/posts/${Long.MAX_VALUE}/comments").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("POST_NOT_FOUND") }
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        val postId = createPostId(users.newAuthorId())

        mockMvc.get("/api/v1/posts/$postId/comments") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun createCommentId(postId: Long, userId: Long, content: String = "댓글"): Long {
        val body = mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            this.content = """{"content":"$content"}"""
        }.andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }

    private fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }
}
