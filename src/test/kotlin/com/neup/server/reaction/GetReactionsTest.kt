package com.neup.server.reaction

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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetReactionsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `내 글에 온 덕분에 빠졌어요와 댓글이 최신순으로 온다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val thanksUserId = users.newAuthorId()
        val commentUserId = users.newAuthorId()
        actions.sendThanks(postId, thanksUserId)
        actions.createCommentId(postId, commentUserId, "첫 목도리 떴어요")

        actions.getReactions(authorId).andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(2) }
            jsonPath("$.items[0].type") { value("COMMENT") }
            jsonPath("$.items[0].postId") { value(postId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].author.id") { value(commentUserId) }
            jsonPath("$.items[0].author.nickname") { isString() }
            jsonPath("$.items[0].content") { value("첫 목도리 떴어요") }
            jsonPath("$.items[0].isRead") { value(false) }
            jsonPath("$.items[0].createdAt") { isString() }
            jsonPath("$.items[1].type") { value("THANKS") }
            jsonPath("$.items[1].author.id") { value(thanksUserId) }
            jsonPath("$.items[1].content") { value(null) }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `내가 내 글에 쓴 댓글은 새 소식에 없다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        actions.createCommentId(postId, authorId)

        actions.getReactions(authorId).andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(0) }
        }
    }

    @Test
    fun `덕분에 빠졌어요를 취소하면 빠지고 다시 보내면 처음 항목이 돌아온다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        val firstIds = actions.reactionIds(authorId)

        actions.cancelThanks(postId, readerId)
        assertEquals(emptyList(), actions.reactionIds(authorId))

        actions.sendThanks(postId, readerId)
        actions.sendThanks(postId, readerId)
        assertEquals(firstIds, actions.reactionIds(authorId))
    }

    @Test
    fun `댓글을 지우면 새 소식에서도 빠진다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        val commentId = actions.createCommentId(postId, readerId)

        actions.deleteComment(postId, commentId, readerId).andExpect { status { isNoContent() } }

        assertEquals(emptyList(), actions.reactionIds(authorId))
    }

    @Test
    fun `다른 사람이 받은 새 소식은 보이지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerId = users.newAuthorId()
        actions.sendThanks(postId, readerId)
        actions.createCommentId(postId, readerId)

        actions.getReactions(readerId).andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(0) }
        }
    }

    @Test
    fun `size만큼 나눠 오고 nextCursor로 다음 페이지를 받는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val readerIds = List(3) { users.newAuthorId() }
        readerIds.forEach { readerId -> actions.sendThanks(postId, readerId) }

        val firstPage = actions.getReactions(authorId, "?size=2").andExpect {
            jsonPath("$.items.length()") { value(2) }
            jsonPath("$.items[0].author.id") { value(readerIds[2]) }
            jsonPath("$.items[1].author.id") { value(readerIds[1]) }
            jsonPath("$.nextCursor") { isString() }
        }.andReturn().response.contentAsString
        val nextCursor = JsonPath.read<String>(firstPage, "$.nextCursor")

        // 남은 것이 없는데 다음 페이지가 있다고 알리지 않습니다.
        actions.getReactions(authorId, "?size=3").andExpect {
            jsonPath("$.items.length()") { value(3) }
            jsonPath("$.nextCursor") { value(null) }
        }
        actions.getReactions(authorId, "?size=2&cursor=$nextCursor").andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].author.id") { value(readerIds[0]) }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `잘못된 cursor나 범위 밖 size는 400으로 응답한다`() {
        val userId = users.newAuthorId()

        listOf("?cursor=abc", "?cursor=0", "?size=0", "?size=51", "?size=abc").forEach { query ->
            actions.getReactions(userId, query).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `로그인 없이 보거나 위조한 토큰으로 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/reactions").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
        mockMvc.get("/api/v1/users/me/reactions") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }
}
