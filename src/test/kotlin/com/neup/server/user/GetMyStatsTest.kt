package com.neup.server.user

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetMyStatsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내 글 수와 내 글들이 받은 덕분에 빠졌어요 합계를 준다`() {
        val myId = users.newAuthorId()
        val firstPostId = createPostId(myId)
        val secondPostId = createPostId(myId)
        val otherPostId = createPostId(users.newAuthorId())
        val readerA = users.newAuthorId()
        val readerB = users.newAuthorId()
        sendThanks(firstPostId, readerA)
        sendThanks(firstPostId, readerB)
        sendThanks(secondPostId, readerA)
        sendThanks(otherPostId, readerA)

        getStats(myId).andExpect {
            status { isOk() }
            jsonPath("$.postCount") { value(2) }
            jsonPath("$.thanksCount") { value(3) }
        }
    }

    @Test
    fun `보낸 것을 취소하면 합계가 줄어든다`() {
        val myId = users.newAuthorId()
        val postId = createPostId(myId)
        val readerId = users.newAuthorId()
        sendThanks(postId, readerId)

        mockMvc.delete("/api/v1/posts/$postId/thanks") { users.bearer(this, readerId) }.andExpect { status { isOk() } }

        getStats(myId).andExpect {
            jsonPath("$.postCount") { value(1) }
            jsonPath("$.thanksCount") { value(0) }
        }
    }

    @Test
    fun `쓴 글과 담은 글과 보낸 글이 없으면 모두 0이다`() {
        val myId = users.newUserId()

        getStats(myId).andExpect {
            status { isOk() }
            jsonPath("$.postCount") { value(0) }
            jsonPath("$.thanksCount") { value(0) }
            jsonPath("$.bookmarkCount") { value(0) }
            jsonPath("$.thankedPostCount") { value(0) }
        }
    }

    @Test
    fun `내가 담아 둔 글 수를 주고 풀면 줄어든다`() {
        val myId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val firstPostId = createPostId(authorId)
        val secondPostId = createPostId(authorId)
        addBookmark(firstPostId, myId)
        addBookmark(secondPostId, myId)
        addBookmark(firstPostId, users.newAuthorId())

        getStats(myId).andExpect {
            jsonPath("$.postCount") { value(0) }
            jsonPath("$.bookmarkCount") { value(2) }
        }
        mockMvc.delete("/api/v1/posts/$firstPostId/bookmarks") { users.bearer(this, myId) }.andExpect { status { isOk() } }
        getStats(myId).andExpect {
            jsonPath("$.bookmarkCount") { value(1) }
        }
    }

    @Test
    fun `내가 덕분에 빠졌어요를 보낸 글 수를 주고 취소하면 줄어든다`() {
        val myId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val firstPostId = createPostId(authorId)
        val secondPostId = createPostId(authorId)
        sendThanks(firstPostId, myId)
        sendThanks(secondPostId, myId)
        sendThanks(firstPostId, users.newAuthorId())
        sendThanks(createPostId(myId), authorId)

        getStats(myId).andExpect {
            jsonPath("$.thankedPostCount") { value(2) }
            jsonPath("$.thanksCount") { value(1) }
        }
        mockMvc.delete("/api/v1/posts/$firstPostId/thanks") { users.bearer(this, myId) }.andExpect { status { isOk() } }
        getStats(myId).andExpect {
            jsonPath("$.thankedPostCount") { value(1) }
        }
    }

    @Test
    fun `로그인 없이 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/stats").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/stats") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `없는 사용자의 토큰이면 401로 응답한다`() {
        getStats(Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun getStats(userId: Long) = mockMvc.get("/api/v1/users/me/stats") { users.bearer(this, userId) }

    private fun addBookmark(postId: Long, userId: Long) {
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, userId) }.andExpect { status { isOk() } }
    }

    private fun sendThanks(postId: Long, userId: Long) {
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, userId) }.andExpect { status { isOk() } }
    }

    private fun createPostId(authorId: Long): Long {
        val response = users.createPost(authorId, postBody()).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
