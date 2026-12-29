package com.neup.server.user

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.auth.AuthService
import com.neup.server.auth.RefreshToken
import com.neup.server.auth.RefreshTokenCookie
import com.neup.server.auth.RefreshTokenRepository
import com.neup.server.auth.TokenHasher
import com.neup.server.comment.CommentService
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostTestUsers
import com.neup.server.reaction.ReactionTestActions
import com.neup.server.thanks.ThanksService
import jakarta.servlet.http.Cookie
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request
import org.springframework.transaction.support.TransactionTemplate
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class WithdrawalTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val withdrawalService: WithdrawalService,
    @Autowired private val thanksService: ThanksService,
    @Autowired private val commentService: CommentService,
    @Autowired private val transactionTemplate: TransactionTemplate,
    @Autowired private val authService: AuthService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val refreshTokenRepository: RefreshTokenRepository,
    @Autowired private val userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `탈퇴하면 모든 기기의 로그인을 끊고 리프레시 쿠키를 비운다`() {
        val userId = users.newAuthorId()
        val tokens = List(2) { authService.issueRefreshToken(userId) }

        withdraw(userId).andExpect {
            status { isNoContent() }
            header { string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")) }
            header { string(HttpHeaders.SET_COOKIE, containsString("Path=/api/v1/auth")) }
        }

        assertTrue(refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId).isEmpty())
        tokens.forEach { token -> refresh(token).andExpect { status { isUnauthorized() } } }
    }

    @Test
    fun `로그인하지 않으면 탈퇴할 수 없다`() {
        mockMvc.delete("/api/v1/users/me").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `탈퇴와 겹쳐 남은 리프레시 토큰은 쓸 수 없고 지워진다`() {
        val userId = users.newAuthorId()
        withdraw(userId)
        val rawToken = TokenHasher.newToken()
        val now = Instant.now()
        refreshTokenRepository.save(RefreshToken(userId, TokenHasher.hash(rawToken), now.plusSeconds(600), now))

        refresh(rawToken).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("INVALID_REFRESH_TOKEN") }
        }

        assertTrue(refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId).isEmpty())
    }

    @Test
    fun `남아 있는 액세스 토큰으로는 로그인이 필요한 요청을 하나도 할 수 없다`() {
        val userId = users.newAuthorId()
        val myPostId = actions.createPostId(userId)
        val otherPostId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(otherPostId, userId)
        val othersCommentId = actions.createCommentId(otherPostId, users.newAuthorId())
        withdraw(userId)

        val requests = listOf(
            Triple(HttpMethod.GET, "/users/me", null),
            Triple(HttpMethod.PATCH, "/users/me", """{"nickname":"새닉네임"}"""),
            Triple(HttpMethod.DELETE, "/users/me", null),
            Triple(HttpMethod.GET, "/users/me/stats", null),
            Triple(HttpMethod.GET, "/users/me/posts", null),
            Triple(HttpMethod.GET, "/users/me/bookmarks", null),
            Triple(HttpMethod.GET, "/users/me/thanks", null),
            Triple(HttpMethod.GET, "/users/me/reactions", null),
            Triple(HttpMethod.GET, "/users/me/reactions/unseen-count", null),
            Triple(HttpMethod.POST, "/users/me/reactions/seen", null),
            Triple(HttpMethod.POST, "/users/me/reactions/1/read", null),
            Triple(HttpMethod.POST, "/posts", PostTestUsers.VALID_POST),
            Triple(HttpMethod.PUT, "/posts/$myPostId", PostTestUsers.VALID_POST),
            Triple(HttpMethod.DELETE, "/posts/$myPostId", null),
            Triple(HttpMethod.POST, "/posts/$otherPostId/thanks", null),
            Triple(HttpMethod.DELETE, "/posts/$otherPostId/thanks", null),
            Triple(HttpMethod.POST, "/posts/$otherPostId/bookmarks", null),
            Triple(HttpMethod.DELETE, "/posts/$otherPostId/bookmarks", null),
            Triple(HttpMethod.POST, "/posts/$otherPostId/comments", """{"content":"댓글"}"""),
            Triple(HttpMethod.DELETE, "/posts/$otherPostId/comments/$commentId", null),
            Triple(HttpMethod.POST, "/posts/$otherPostId/reports", """{"reason":"SPAM"}"""),
            Triple(HttpMethod.POST, "/posts/$otherPostId/comments/$othersCommentId/reports", """{"reason":"SPAM"}""")
        )
        requests.forEach { (method, path, body) ->
            val response = mockMvc.request(method, "/api/v1$path") {
                users.bearer(this, userId)
                if (body != null) {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                }
            }.andReturn().response
            assertEquals(401, response.status, "$method $path")
        }
    }

    @Test
    fun `탈퇴한 사람의 글은 모든 목록과 숫자에서 빠지고 지운 글처럼 404로 응답한다`() {
        val authorId = users.newAuthorId()
        val readerId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val otherPostId = actions.createPostId(users.newAuthorId())
        val commentId = actions.createCommentId(postId, readerId)
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, readerId) }
        val totalBefore = totalPostCount()

        withdraw(authorId)

        assertEquals(totalBefore - 1, totalPostCount())
        getAs("/api/v1/posts?size=50", readerId).andExpect { jsonPath("$.items[?(@.id == $postId)]") { isEmpty() } }
        getAs("/api/v1/posts/$otherPostId/related-posts?size=50", readerId).andExpect {
            jsonPath("$.items[?(@.id == $postId)]") { isEmpty() }
        }
        getAs("/api/v1/users/me/bookmarks", readerId).andExpect { jsonPath("$.items") { isEmpty() } }
        getAs("/api/v1/users/me/stats", readerId).andExpect { jsonPath("$.bookmarkCount") { value(0) } }
        val hiddenPaths = listOf(
            "/api/v1/posts/$postId",
            "/api/v1/posts/$postId/comments",
            "/api/v1/posts/$postId/related-posts",
            "/api/v1/users/$authorId",
            "/api/v1/users/$authorId/posts"
        )
        hiddenPaths.forEach { path ->
            getAs(path, readerId).andExpect { status { isNotFound() } }
            getAs(path, authorId).andExpect { status { isNotFound() } }
            mockMvc.get(path).andExpect { status { isNotFound() } }
        }
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, readerId) }.andExpect { status { isNotFound() } }
        actions.sendThanks(postId, readerId).andExpect { status { isNotFound() } }
        actions.deleteComment(postId, commentId, readerId).andExpect { status { isNotFound() } }
        report("/api/v1/posts/$postId/reports", readerId).andExpect { status { isNotFound() } }
    }

    @Test
    fun `탈퇴한 사람의 댓글과 반응은 목록과 수와 글쓴이의 새 소식에서 빠진다`() {
        val authorId = users.newAuthorId()
        val leaverId = users.newAuthorId()
        val stayerId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        actions.sendThanks(postId, stayerId)
        actions.sendThanks(postId, leaverId)
        val keptCommentId = actions.createCommentId(postId, stayerId)
        val commentId = actions.createCommentId(postId, leaverId)
        actions.createCommentId(postId, leaverId)
        val leaverReactionId = actions.reactionIds(authorId).first()

        withdraw(leaverId)

        mockMvc.get("/api/v1/posts/$postId").andExpect {
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.commentCount") { value(1) }
        }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect {
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(keptCommentId) }
        }
        assertEquals(2, actions.reactionIds(authorId).size)
        getAs("/api/v1/users/me/reactions/unseen-count", authorId).andExpect { jsonPath("$.count") { value(2) } }
        getAs("/api/v1/users/me/stats", authorId).andExpect { jsonPath("$.thanksCount") { value(1) } }
        mockMvc.post("/api/v1/users/me/reactions/$leaverReactionId/read") { users.bearer(this, authorId) }.andExpect {
            status { isNotFound() }
        }
        report("/api/v1/posts/$postId/comments/$commentId/reports", stayerId).andExpect { status { isNotFound() } }
    }

    @Test
    fun `이미 숨긴 댓글은 탈퇴할 때 댓글 수에서 다시 빼지 않는다`() {
        val leaverId = users.newAuthorId()
        val postId = actions.createPostId(users.newAuthorId())
        actions.createCommentId(postId, users.newAuthorId())
        val hiddenCommentId = actions.createCommentId(postId, leaverId)
        hideComment(postId, hiddenCommentId)

        withdraw(leaverId)
        assertCounts(postId)
        changeStatus(hiddenCommentId, "RESTORED")
        assertCounts(postId)

        assertEquals(1, countOf(postId, "comment_count"))
    }

    @Test
    fun `탈퇴한 사람의 닉네임은 다른 사람이 쓸 수 없다`() {
        val userId = users.newAuthorId()
        val nickname = userRepository.findById(userId).get().nickname
        withdraw(userId)

        mockMvc.request(HttpMethod.PATCH, "/api/v1/users/me") {
            users.bearer(this, users.newUserId())
            contentType = MediaType.APPLICATION_JSON
            content = """{"nickname":"$nickname"}"""
        }.andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("NICKNAME_DUPLICATED") }
        }
    }

    @Test
    fun `동시에 여러 번 탈퇴해도 한 번만 처리하고 수를 한 번만 뺀다`() {
        val leaverId = users.newAuthorId()
        val postId = actions.createPostId(users.newAuthorId())
        actions.sendThanks(postId, leaverId)
        actions.createCommentId(postId, leaverId)

        val results = runTogether(List(3) { { withdrawalService.withdraw(leaverId) } })

        assertEquals(1, results.count { it.isSuccess })
        assertTrue(results.mapNotNull { it.exceptionOrNull() }.all { it is ApiException })
        assertEquals(0, countOf(postId, "thanks_count"))
        assertCounts(postId)
    }

    @Test
    fun `같은 글들에 반응한 여러 사람이 동시에 탈퇴해도 서로 막지 않고 수가 맞는다`() {
        val postIds = List(4) { actions.createPostId(users.newAuthorId()) }
        val leaverIds = List(4) { users.newAuthorId() }
        leaverIds.forEachIndexed { index, leaverId ->
            val ordered = if (index % 2 == 0) postIds else postIds.reversed()
            ordered.forEach { postId ->
                actions.sendThanks(postId, leaverId)
                actions.createCommentId(postId, leaverId)
            }
        }

        val results = runTogether(leaverIds.map { leaverId -> { withdrawalService.withdraw(leaverId) } })

        results.forEach { it.getOrThrow() }
        postIds.forEach { postId ->
            assertCounts(postId)
            assertEquals(0, countOf(postId, "thanks_count"))
        }
    }

    @Test
    fun `덕분에 빠졌어요를 보내면서 탈퇴해도 수가 어긋나지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        repeat(10) {
            val leaverId = users.newAuthorId()

            runTogether(
                listOf({ thanksService.send(leaverId, postId) }, { withdrawalService.withdraw(leaverId) })
            )

            assertNotNull(jdbcTemplate.queryForObject("select withdrawn_at from users where id = ?", Timestamp::class.java, leaverId))
            assertCounts(postId)
        }
        assertEquals(0, countOf(postId, "thanks_count"))
    }

    @Test
    fun `댓글을 숨기면서 탈퇴해도 댓글 수를 두 번 빼지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        repeat(10) {
            val leaverId = users.newAuthorId()
            val commentId = actions.createCommentId(postId, leaverId)

            val results = runTogether(
                listOf({ hideComment(postId, commentId) }, { withdrawalService.withdraw(leaverId) })
            )

            results.forEach { it.getOrThrow() }
            assertCounts(postId)
        }
        assertEquals(0, countOf(postId, "comment_count"))
    }

    @Test
    fun `글쓴이가 댓글을 지우면서 댓글 쓴 사람이 탈퇴해도 댓글 수를 두 번 빼지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        repeat(10) {
            val leaverId = users.newAuthorId()
            val commentId = actions.createCommentId(postId, leaverId)

            val results = runTogether(
                listOf(
                    { commentService.delete(authorId, postId, commentId) },
                    { withdrawalService.withdraw(leaverId) }
                )
            )

            results.last().getOrThrow()
            assertCounts(postId)
        }
        assertEquals(0, countOf(postId, "comment_count"))
    }

    @Test
    fun `탈퇴가 끝나기를 기다렸다가 지우면 댓글을 남기고 되돌린 뒤에도 댓글 수가 맞는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val leaverId = users.newAuthorId()
        val commentId = actions.createCommentId(postId, leaverId)

        val result = Executors.newSingleThreadExecutor().use { executor ->
            val deleting = transactionTemplate.execute {
                withdrawalService.withdraw(leaverId)
                val task = executor.submit(
                    Callable { runCatching { commentService.delete(authorId, postId, commentId) } }
                )
                waitUntilBlocked()
                task
            }
            deleting.get(30, TimeUnit.SECONDS)
        }

        assertEquals(ErrorCode.COMMENT_NOT_FOUND, (result.exceptionOrNull() as? ApiException)?.errorCode)
        assertCounts(postId)
        withdrawalService.restore(leaverId)
        assertCounts(postId)
        assertEquals(1, countOf(postId, "comment_count"))
    }

    @Test
    fun `같은 계정으로 다시 로그인하면 글과 댓글과 반응과 담아 둔 글과 닉네임이 모두 돌아온다`() {
        val providerUserId = UUID.randomUUID().toString()
        val leaverId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
        val nickname = userRepository.findById(leaverId).get().nickname
        val authorId = users.newAuthorId()
        val readerId = users.newAuthorId()
        val leaverPostId = actions.createPostId(leaverId)
        actions.sendThanks(leaverPostId, readerId)
        actions.createCommentId(leaverPostId, readerId)
        val postId = actions.createPostId(authorId)
        actions.sendThanks(postId, leaverId)
        actions.createCommentId(postId, leaverId)
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, leaverId) }
        val leaverReactions = actions.reactionIds(leaverId)
        val authorReactions = actions.reactionIds(authorId)
        withdraw(leaverId)
        assertTrue(actions.reactionIds(authorId).isEmpty())

        assertEquals(leaverId, userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id)

        refresh(authService.issueRefreshToken(leaverId)).andExpect { status { isOk() } }
        getAs("/api/v1/users/me", leaverId).andExpect { jsonPath("$.nickname") { value(nickname) } }
        getAs("/api/v1/users/me/stats", leaverId).andExpect {
            jsonPath("$.postCount") { value(1) }
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.bookmarkCount") { value(1) }
        }
        mockMvc.get("/api/v1/posts/$leaverPostId").andExpect {
            status { isOk() }
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.commentCount") { value(1) }
        }
        mockMvc.get("/api/v1/users/$leaverId").andExpect { status { isOk() } }
        getAs("/api/v1/posts/$postId", leaverId).andExpect {
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.commentCount") { value(1) }
            jsonPath("$.isThanked") { value(true) }
            jsonPath("$.isBookmarked") { value(true) }
        }
        mockMvc.get("/api/v1/posts/$postId/comments").andExpect { jsonPath("$.items.length()") { value(1) } }
        assertEquals(leaverReactions, actions.reactionIds(leaverId))
        assertEquals(authorReactions, actions.reactionIds(authorId))
    }

    @Test
    fun `탈퇴한 동안 숨기거나 되살린 댓글도 되돌린 뒤 댓글 수가 맞는다`() {
        val leaverId = users.newAuthorId()
        val postId = actions.createPostId(users.newAuthorId())
        val hiddenBeforeId = actions.createCommentId(postId, leaverId)
        val hiddenDuringId = actions.createCommentId(postId, leaverId)
        actions.createCommentId(postId, leaverId)
        hideComment(postId, hiddenBeforeId)
        withdraw(leaverId)

        changeStatus(hiddenBeforeId, "RESTORED")
        hideComment(postId, hiddenDuringId)
        assertCounts(postId)
        withdrawalService.restore(leaverId)

        assertEquals(2, countOf(postId, "comment_count"))
        assertCounts(postId)
    }

    @Test
    fun `지운 글과 신고로 숨긴 글은 되돌려도 다른 사람에게 보이지 않는다`() {
        val leaverId = users.newAuthorId()
        val deletedPostId = actions.createPostId(leaverId)
        val hiddenPostId = actions.createPostId(leaverId)
        mockMvc.delete("/api/v1/posts/$deletedPostId") { users.bearer(this, leaverId) }
        jdbcTemplate.update("insert into hidden_contents (target_type, post_id) values ('POST', ?)", hiddenPostId)
        withdraw(leaverId)

        withdrawalService.restore(leaverId)

        mockMvc.get("/api/v1/posts/$deletedPostId").andExpect { status { isNotFound() } }
        mockMvc.get("/api/v1/posts/$hiddenPostId").andExpect { status { isNotFound() } }
        getAs("/api/v1/posts/$hiddenPostId", leaverId).andExpect { jsonPath("$.isHidden") { value(true) } }
    }

    @Test
    fun `동시에 여러 번 로그인해도 수를 한 번만 되돌린다`() {
        val providerUserId = UUID.randomUUID().toString()
        val leaverId = userService.findOrCreate(AuthProvider.GOOGLE, providerUserId).id
        val postId = actions.createPostId(users.newAuthorId())
        actions.sendThanks(postId, leaverId)
        actions.createCommentId(postId, leaverId)
        withdraw(leaverId)

        val results = runTogether(List(3) { { userService.findOrCreate(AuthProvider.GOOGLE, providerUserId).id } })

        results.forEach { assertEquals(leaverId, it.getOrThrow()) }
        assertEquals(1, countOf(postId, "thanks_count"))
        assertCounts(postId)
    }

    @Test
    fun `탈퇴하지 않은 사람을 되돌려도 수가 바뀌지 않는다`() {
        val userId = users.newAuthorId()
        val postId = actions.createPostId(users.newAuthorId())
        actions.sendThanks(postId, userId)

        withdrawalService.restore(userId)

        assertEquals(1, countOf(postId, "thanks_count"))
    }

    @Test
    fun `되돌리고 탈퇴하기를 1분에 3번 넘게 반복하면 429로 응답한다`() {
        val userId = users.newAuthorId()
        // 분이 바뀌면 횟수를 새로 세므로, 분이 한 번 바뀌어도 넘도록 두 배보다 많이 보냅니다.
        val statuses = List(7) {
            val status = withdraw(userId).andReturn().response.status
            withdrawalService.restore(userId)
            status
        }

        assertEquals(List(3) { 204 }, statuses.take(3))
        assertTrue(429 in statuses)
    }

    private fun runTogether(tasks: List<() -> Any?>): List<Result<Any?>> =
        Executors.newFixedThreadPool(tasks.size).use { executor ->
            executor.invokeAll(tasks.map { task -> Callable { runCatching { task() } } })
                .map { it.get(30, TimeUnit.SECONDS) }
        }

    private fun waitUntilBlocked() {
        val deadline = Instant.now().plusSeconds(10)
        while (Instant.now().isBefore(deadline)) {
            val blocked = jdbcTemplate.queryForObject(
                "select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'",
                Int::class.java
            ) ?: 0
            if (blocked > 0) return
            Thread.sleep(20)
        }
        error("잠금을 기다리는 요청이 없음")
    }

    // 저장해 둔 수가 실제로 보이는 반응의 수와 같은지 확인합니다.
    private fun assertCounts(postId: Long) {
        val thanks = jdbcTemplate.queryForObject(
            """
            select count(*) from post_thanks t join users u on u.id = t.user_id
            where t.post_id = ? and u.withdrawn_at is null
            """,
            Int::class.java,
            postId
        )
        val comments = jdbcTemplate.queryForObject(
            """
            select count(*) from post_comments c join users u on u.id = c.author_id
            where c.post_id = ? and c.hidden_at is null and u.withdrawn_at is null
            """,
            Int::class.java,
            postId
        )
        assertEquals(thanks, countOf(postId, "thanks_count"))
        assertEquals(comments, countOf(postId, "comment_count"))
    }

    private fun countOf(postId: Long, column: String): Int? =
        jdbcTemplate.queryForObject("select $column from posts where id = ?", Int::class.java, postId)

    private fun hideComment(postId: Long, commentId: Long) {
        jdbcTemplate.update(
            "insert into hidden_contents (target_type, post_id, comment_id) values ('COMMENT', ?, ?)",
            postId,
            commentId
        )
    }

    private fun changeStatus(commentId: Long, status: String) {
        jdbcTemplate.update("update hidden_contents set status = ? where comment_id = ?", status, commentId)
    }

    private fun totalPostCount(): Int {
        val body = mockMvc.get("/api/v1/posts").andReturn().response.contentAsString
        return JsonPath.read(body, "$.totalCount")
    }

    private fun report(path: String, userId: Long): ResultActionsDsl =
        mockMvc.post(path) {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"reason":"SPAM"}"""
        }

    private fun refresh(token: String): ResultActionsDsl =
        mockMvc.post("/api/v1/auth/refresh") { cookie(Cookie(RefreshTokenCookie.NAME, token)) }

    private fun withdraw(userId: Long): ResultActionsDsl =
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, userId) }

    private fun getAs(path: String, userId: Long): ResultActionsDsl = mockMvc.get(path) { users.bearer(this, userId) }
}
