package com.neup.server.reaction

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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class UnseenReactionTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `새 반응이 오면 안 본 수가 늘고 봤음 처리하면 0이 된다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        actions.createCommentId(postId, readerId)

        unseenCount(authorId).andExpect {
            status { isOk() }
            jsonPath("$.count") { value(2) }
        }
        markSeen(authorId).andExpect { status { isNoContent() } }
        unseenCount(authorId).andExpect { jsonPath("$.count") { value(0) } }

        actions.createCommentId(postId, users.newAuthorId())
        unseenCount(authorId).andExpect { jsonPath("$.count") { value(1) } }
    }

    @Test
    fun `봤음 처리는 항목의 읽음 상태를 바꾸지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        actions.sendThanks(postId, users.newAuthorId())

        markSeen(authorId)

        actions.getReactions(authorId).andExpect {
            jsonPath("$.items[0].isRead") { value(false) }
        }
    }

    @Test
    fun `보내기와 취소를 반복해도 본 반응이 다시 안 본 것이 되지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        markSeen(authorId)

        repeat(3) {
            actions.cancelThanks(postId, readerId)
            actions.sendThanks(postId, readerId)
        }

        unseenCount(authorId).andExpect { jsonPath("$.count") { value(0) } }
    }

    @Test
    fun `취소한 덕분에 빠졌어요와 지운 댓글은 안 본 수에서 빠진다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        val commentId = actions.createCommentId(postId, readerId)

        actions.cancelThanks(postId, readerId)
        actions.deleteComment(postId, commentId, readerId)

        unseenCount(authorId).andExpect { jsonPath("$.count") { value(0) } }
    }

    @Test
    fun `다른 사람의 반응과 봤음 처리는 내 안 본 수에 영향이 없다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)

        unseenCount(readerId).andExpect { jsonPath("$.count") { value(0) } }
        markSeen(readerId).andExpect { status { isNoContent() } }
        unseenCount(authorId).andExpect { jsonPath("$.count") { value(1) } }
    }

    @Test
    fun `받은 반응이 없어도 봤음 처리는 204로 응답한다`() {
        val userId = users.newAuthorId()

        markSeen(userId).andExpect { status { isNoContent() } }
        markSeen(userId).andExpect { status { isNoContent() } }
        unseenCount(userId).andExpect { jsonPath("$.count") { value(0) } }
    }

    @Test
    fun `로그인 없이 보내거나 위조한 토큰이면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/reactions/unseen-count").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.post("/api/v1/users/me/reactions/seen").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.post("/api/v1/users/me/reactions/seen") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `탈퇴 등으로 없는 사용자의 토큰이면 401로 응답한다`() {
        unseenCount(Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        markSeen(Long.MAX_VALUE).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.get("/api/v1/users/me/reactions") { users.bearer(this, Long.MAX_VALUE) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.post("/api/v1/users/me/reactions/1/read") { users.bearer(this, Long.MAX_VALUE) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun unseenCount(userId: Long): ResultActionsDsl =
        mockMvc.get("/api/v1/users/me/reactions/unseen-count") { users.bearer(this, userId) }

    private fun markSeen(userId: Long): ResultActionsDsl =
        mockMvc.post("/api/v1/users/me/reactions/seen") { users.bearer(this, userId) }
}
