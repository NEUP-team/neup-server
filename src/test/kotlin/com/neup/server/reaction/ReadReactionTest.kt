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
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ReadReactionTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `내가 받은 새 소식을 읽음 처리하면 그 항목만 읽음이 된다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        actions.createCommentId(postId, readerId)
        val reactionIds = actions.reactionIds(authorId)

        markRead(reactionIds[1], authorId).andExpect { status { isNoContent() } }

        actions.getReactions(authorId).andExpect {
            jsonPath("$.items[0].isRead") { value(false) }
            jsonPath("$.items[1].isRead") { value(true) }
        }
    }

    @Test
    fun `이미 읽은 것을 다시 읽음 처리해도 204로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        actions.sendThanks(postId, users.newAuthorId())
        val reactionId = actions.reactionIds(authorId).first()

        markRead(reactionId, authorId).andExpect { status { isNoContent() } }
        markRead(reactionId, authorId).andExpect { status { isNoContent() } }
    }

    @Test
    fun `남이 받은 새 소식은 없는 것과 같이 404로 응답하고 읽음이 되지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        val reactionId = actions.reactionIds(authorId).first()

        markRead(reactionId, readerId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("REACTION_NOT_FOUND") }
        }
        actions.getReactions(authorId).andExpect {
            jsonPath("$.items[0].isRead") { value(false) }
        }
    }

    @Test
    fun `없거나 취소된 새 소식이면 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        val reactionId = actions.reactionIds(authorId).first()
        actions.cancelThanks(postId, readerId)

        markRead(reactionId, authorId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("REACTION_NOT_FOUND") }
        }
        markRead(Long.MAX_VALUE, authorId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("REACTION_NOT_FOUND") }
        }
    }

    @Test
    fun `숫자가 아닌 번호는 400으로 응답한다`() {
        mockMvc.post("/api/v1/users/me/reactions/abc/read") { users.bearer(this, users.newAuthorId()) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `로그인 없이 보내거나 위조한 토큰이면 401로 응답한다`() {
        mockMvc.post("/api/v1/users/me/reactions/1/read").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.post("/api/v1/users/me/reactions/1/read") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun markRead(reactionId: Long, userId: Long): ResultActionsDsl =
        mockMvc.post("/api/v1/users/me/reactions/$reactionId/read") { users.bearer(this, userId) }
}
