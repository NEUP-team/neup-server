package com.neup.server.reaction

import com.jayway.jsonpath.JsonPath
import com.neup.server.post.PostTestUsers
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

class ReactionTestActions(
    private val mockMvc: MockMvc,
    private val users: PostTestUsers
) {

    fun createPostId(authorId: Long): Long {
        val body = users.createPost(authorId).andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }

    fun sendThanks(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/thanks") { users.bearer(this, userId) }

    fun cancelThanks(postId: Long, userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/posts/$postId/thanks") { users.bearer(this, userId) }

    fun createCommentId(postId: Long, userId: Long, text: String = "덕분에 빠졌어요"): Long {
        val body = mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"content":"$text"}"""
        }.andReturn().response.contentAsString
        return JsonPath.read<Number>(body, "$.id").toLong()
    }

    fun deleteComment(postId: Long, commentId: Long, userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/posts/$postId/comments/$commentId") { users.bearer(this, userId) }

    fun getReactions(userId: Long, query: String = ""): ResultActionsDsl =
        mockMvc.get("/api/v1/users/me/reactions$query") { users.bearer(this, userId) }

    fun reactionIds(userId: Long): List<Long> {
        val body = getReactions(userId).andReturn().response.contentAsString
        return JsonPath.read<List<Number>>(body, "$.items[*].id").map { it.toLong() }
    }
}
