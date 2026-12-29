package com.neup.server.sanction

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.auth.AuthService
import com.neup.server.auth.OAuth2LoginSuccessHandler
import com.neup.server.auth.RefreshTokenCookie
import com.neup.server.auth.RefreshTokenRepository
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.moderation.CheckedContent
import com.neup.server.post.PostCategory
import com.neup.server.post.PostRequest
import com.neup.server.post.PostService
import com.neup.server.post.PostTestUsers
import com.neup.server.reaction.ReactionTestActions
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.WithdrawalService
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken
import org.springframework.security.oauth2.core.user.DefaultOAuth2User
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class SanctionTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val withdrawalService: WithdrawalService,
    @Autowired private val authService: AuthService,
    @Autowired private val refreshTokenRepository: RefreshTokenRepository,
    @Autowired private val successHandler: OAuth2LoginSuccessHandler,
    @Autowired private val postService: PostService,
    @Autowired private val transactionTemplate: TransactionTemplate,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `처음은 안내, 두 번째는 7일 쓰기 정지, 세 번째는 이용 정지다`() {
        val userId = users.newAuthorId()

        val firstPostId = actions.createPostId(userId)
        remove(firstPostId)
        assertEquals(1, levelOf(userId))
        assertEquals(listOf("WARNED", "POST_HIDDEN"), reactionTypes(userId))
        users.createPost(userId).andExpect { status { isCreated() } }

        val secondPostId = latestPostId(userId)
        remove(secondPostId)
        assertEquals(2, levelOf(userId))
        assertEquals("WRITE_SUSPENDED", reactionTypes(userId).first())
        val until = assertNotNull(writeSuspendedUntil(userId))
        assertTrue(Duration.between(Instant.now(), until) in Duration.ofDays(7).minusMinutes(1)..Duration.ofDays(7))

        endWriteSuspension(userId)
        val thirdPostId = actions.createPostId(userId)
        remove(thirdPostId)
        assertEquals(3, levelOf(userId))
        assertEquals(1, countOf("reactions where recipient_id = $userId and type = 'WRITE_SUSPENDED'"))
        getSanction(userId).andExpectError(ErrorCode.ACCOUNT_SUSPENDED)
    }

    @Test
    fun `쓰기 정지 중에는 글과 댓글과 닉네임을 쓸 수 없고 다른 것은 할 수 있다`() {
        val userId = newSuspendedUserId()
        val myPostId = latestVisiblePostId(userId)
        val otherPostId = actions.createPostId(users.newAuthorId())
        val usedUnits = usedCheckUnits(userId)

        users.createPost(userId).andExpectError(ErrorCode.WRITE_SUSPENDED)
        send(HttpMethod.PUT, "/api/v1/posts/$myPostId", userId, PostTestUsers.VALID_POST)
            .andExpectError(ErrorCode.WRITE_SUSPENDED)
        send(HttpMethod.POST, "/api/v1/posts/$otherPostId/comments", userId, """{"content":"댓글"}""")
            .andExpectError(ErrorCode.WRITE_SUSPENDED)
        send(HttpMethod.PATCH, "/api/v1/users/me", userId, """{"nickname":"새닉네임"}""")
            .andExpectError(ErrorCode.WRITE_SUSPENDED)
        assertEquals(usedUnits, usedCheckUnits(userId))

        actions.sendThanks(otherPostId, userId).andExpect { status { isOk() } }
        send(HttpMethod.POST, "/api/v1/posts/$otherPostId/bookmarks", userId).andExpect { status { isOk() } }
        send(HttpMethod.POST, "/api/v1/posts/$otherPostId/reports", userId, """{"reason":"SPAM"}""")
            .andExpect { status { isNoContent() } }
        send(HttpMethod.DELETE, "/api/v1/posts/$myPostId", userId).andExpect { status { isNoContent() } }
        send(HttpMethod.DELETE, "/api/v1/users/me", userId).andExpect { status { isNoContent() } }
    }

    @Test
    fun `검사를 기다리는 사이 쓰기 정지되면 저장하지 않는다`() {
        val userId = newSuspendedUserId()
        val request = PostRequest(
            subjectName = "뜨개질",
            category = PostCategory.HOBBY,
            reason = "이유"
        )

        val error = assertFailsWith<ApiException> { postService.create(userId, request, CheckedContent.CLEAN) }

        assertEquals(ErrorCode.WRITE_SUSPENDED, error.errorCode)
    }

    @Test
    fun `쓰기 정지는 정한 시각이 지나면 풀린다`() {
        val userId = newSuspendedUserId()

        endWriteSuspension(userId)

        getSanction(userId).andExpect {
            status { isOk() }
            jsonPath("$.writeSuspendedUntil") { value(null) }
        }
        users.createPost(userId).andExpect { status { isCreated() } }
    }

    @Test
    fun `안내를 받기 전에 쓴 글을 여러 개 내려도 한 단계만 올린다`() {
        val userId = users.newAuthorId()
        val postIds = List(3) { actions.createPostId(userId) }

        postIds.forEach { remove(it) }

        assertEquals(1, levelOf(userId))
        assertEquals(1, reactionTypes(userId).count { it == "WARNED" })
    }

    @Test
    fun `같은 사람의 글을 동시에 내려도 위반을 빠뜨리지 않는다`() {
        val userId = users.newAuthorId()
        val postIds = List(4) { actions.createPostId(userId) }
        val executor = Executors.newFixedThreadPool(4)

        executor.invokeAll(postIds.map { Callable { remove(it) } }).forEach { it.get() }
        executor.shutdown()

        assertEquals(4, countOf("user_violations where user_id = $userId"))
        assertEquals(1, levelOf(userId))
        assertEquals(1, reactionTypes(userId).count { it == "WARNED" })
    }

    @Test
    fun `먼저 내린 글의 처리가 끝나기를 기다렸다가 내려도 안내를 한 번만 보낸다`() {
        val userId = users.newAuthorId()
        val firstPostId = actions.createPostId(userId)
        val secondPostId = actions.createPostId(userId)
        val executor = Executors.newSingleThreadExecutor()

        val second = transactionTemplate.execute {
            remove(firstPostId)
            executor.submit { remove(secondPostId) }.also { waitUntilBlocked() }
        }
        assertNotNull(second).get()
        executor.shutdown()

        assertEquals(1, levelOf(userId))
        assertEquals(1, reactionTypes(userId).count { it == "WARNED" })
    }

    @Test
    fun `안내를 받은 뒤에 고친 글은 그 뒤에 쓴 것으로 본다`() {
        val userId = users.newAuthorId()
        val oldPostId = actions.createPostId(userId)
        remove(actions.createPostId(userId))

        send(HttpMethod.PUT, "/api/v1/posts/$oldPostId", userId, PostTestUsers.VALID_POST).andExpect { status { isOk() } }
        remove(oldPostId)

        assertEquals(2, levelOf(userId))
    }

    @Test
    fun `댓글을 내리면 댓글을 쓴 사람을 제재하고 댓글 내용과 함께 알린다`() {
        val authorId = users.newAuthorId()
        val commenterId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val commentId = actions.createCommentId(postId, commenterId, "나쁜 댓글")

        remove(postId, commentId)

        assertEquals(1, levelOf(commenterId))
        assertNull(levelOf(authorId))
        actions.getReactions(commenterId).andExpect {
            jsonPath("$.items[0].type") { value("WARNED") }
            jsonPath("$.items[0].postId") { value(postId) }
            jsonPath("$.items[0].content") { value("나쁜 댓글") }
            jsonPath("$.items[0].author.id") { value(commenterId) }
        }
        send(HttpMethod.GET, "/api/v1/users/me/reactions/unseen-count", commenterId)
            .andExpect { jsonPath("$.count") { value(2) } }
        val warnedId = actions.reactionIds(commenterId).first()
        send(HttpMethod.POST, "/api/v1/users/me/reactions/$warnedId/read", commenterId)
            .andExpect { status { isNoContent() } }
    }

    @Test
    fun `신고로 숨기기만 하고 확인하기 전에는 제재하지 않는다`() {
        val userId = users.newAuthorId()
        val postId = actions.createPostId(userId)

        insertHidden(postId, null, "HIDDEN")

        assertNull(levelOf(userId))
        setHidden(postId, "status = 'REMOVED'")
        assertEquals(1, levelOf(userId))
    }

    @Test
    fun `음란·불법이면 처음이어도 바로 이용 정지하고, 표시를 나중에 바꿔도 다시 계산한다`() {
        val userId = users.newAuthorId()
        val postId = actions.createPostId(userId)
        insertHidden(postId, null, "HIDDEN")
        setHidden(postId, "is_sexual_or_illegal = true")
        assertNull(levelOf(userId))

        setHidden(postId, "status = 'REMOVED'")
        assertEquals(3, levelOf(userId))
        assertEquals(listOf("POST_HIDDEN"), reactionTypes(userId))

        setHidden(postId, "is_sexual_or_illegal = false")
        assertEquals(1, levelOf(userId))
        users.createPost(userId).andExpect { status { isCreated() } }
        setHidden(postId, "is_sexual_or_illegal = true")
        assertEquals(3, levelOf(userId))
    }

    @Test
    fun `되살리면 제재가 풀리고 음란·불법 표시도 지워져 다시 내려도 이용 정지되지 않는다`() {
        val userId = users.newAuthorId()
        val postId = actions.createPostId(userId)
        insertHidden(postId, null, "REMOVED", isSexualOrIllegal = true)
        assertEquals(3, levelOf(userId))

        setHidden(postId, "status = 'RESTORED'")
        assertEquals(0, levelOf(userId))
        users.createPost(userId).andExpect { status { isCreated() } }

        setHidden(postId, "status = 'REMOVED'")
        assertEquals(1, levelOf(userId))
    }

    @Test
    fun `앞의 위반을 되살리면 뒤의 제재도 한 단계 낮아진다`() {
        val userId = users.newAuthorId()
        val firstPostId = actions.createPostId(userId)
        remove(firstPostId)
        remove(actions.createPostId(userId))
        users.createPost(userId).andExpectError(ErrorCode.WRITE_SUSPENDED)

        setHidden(firstPostId, "status = 'RESTORED'")

        assertEquals(1, levelOf(userId))
        users.createPost(userId).andExpect { status { isCreated() } }
    }

    @Test
    fun `운영자가 위반을 직접 취소하거나 확인 목록의 줄을 지워도 제재가 풀린다`() {
        val userId = users.newAuthorId()
        val postId = actions.createPostId(userId)
        insertHidden(postId, null, "REMOVED", isSexualOrIllegal = true)

        jdbcTemplate.update("update user_violations set canceled_at = now() where user_id = ?", userId)
        assertEquals(0, levelOf(userId))

        val otherPostId = actions.createPostId(userId)
        remove(otherPostId)
        assertEquals(1, levelOf(userId))
        jdbcTemplate.update("delete from hidden_contents where post_id = ?", otherPostId)
        assertEquals(0, levelOf(userId))
    }

    @Test
    fun `자동 검사 확인 목록에서 내려도 제재하고 그대로 두면 풀린다`() {
        val userId = users.newAuthorId()
        val postId = actions.createPostId(userId)
        jdbcTemplate.update(
            """
            insert into flagged_contents (
                target_type, post_id, is_fully_checked, reasons, content_snapshot, created_at
            )
            values ('POST', ?, true, '시험', '내용', now())
            on conflict (post_id, comment_id) do nothing
            """,
            postId
        )

        setFlagged(postId, "status = 'REMOVED'")
        assertEquals(1, levelOf(userId))
        setFlagged(postId, "is_sexual_or_illegal = true")
        assertEquals(3, levelOf(userId))
        setFlagged(postId, "status = 'KEPT'")
        assertEquals(0, levelOf(userId))
        setFlagged(postId, "status = 'REMOVED'")
        assertEquals(1, levelOf(userId))
    }

    @Test
    fun `어긴 글이 완전히 지워져도 몇 번째 위반인지 남는다`() {
        val userId = users.newAuthorId()
        val postId = actions.createPostId(userId)
        remove(postId)

        jdbcTemplate.update("delete from posts where id = ?", postId)

        assertEquals(1, levelOf(userId))
        remove(actions.createPostId(userId))
        assertEquals(2, levelOf(userId))
    }

    @Test
    fun `계정이 완전히 지워지면 위반과 제재 기록도 함께 지운다`() {
        val userId = users.newAuthorId()
        remove(actions.createPostId(userId))

        jdbcTemplate.update("delete from users where id = ?", userId)

        assertEquals(0, countOf("user_violations where user_id = $userId"))
        assertEquals(0, countOf("user_sanctions where user_id = $userId"))
    }

    @Test
    fun `이용이 정지되면 남은 액세스 토큰으로 아무것도 바꾸지 못하고 읽기와 로그아웃만 된다`() {
        val userId = users.newAuthorId()
        val otherPostId = actions.createPostId(users.newAuthorId())
        ban(userId)

        val requests = listOf(
            HttpMethod.POST to "/api/v1/posts",
            HttpMethod.POST to "/api/v1/posts/$otherPostId/thanks",
            HttpMethod.DELETE to "/api/v1/posts/$otherPostId/bookmarks",
            HttpMethod.POST to "/api/v1/posts/$otherPostId/reports",
            HttpMethod.POST to "/api/v1/users/me/reactions/seen",
            HttpMethod.PATCH to "/api/v1/users/me",
            HttpMethod.DELETE to "/api/v1/users/me"
        )
        requests.forEach { (method, path) -> send(method, path, userId).andExpectError(ErrorCode.ACCOUNT_SUSPENDED) }
        assertNull(userRepository.findById(userId).get().withdrawnAt)

        send(HttpMethod.GET, "/api/v1/posts/$otherPostId", userId).andExpect { status { isOk() } }
        send(HttpMethod.HEAD, "/api/v1/posts/$otherPostId", userId).andExpect { status { isOk() } }
        send(HttpMethod.POST, "/api/v1/auth/logout", userId).andExpect { status { isNoContent() } }
        users.createPost(users.newAuthorId()).andExpect { status { isCreated() } }
    }

    @Test
    fun `이용이 정지되면 재발급하지 않고 그 사람의 로그인을 모두 지운다`() {
        val userId = users.newAuthorId()
        val token = authService.issueRefreshToken(userId)
        authService.issueRefreshToken(userId)
        ban(userId)

        mockMvc.post("/api/v1/auth/refresh") { cookie(Cookie(RefreshTokenCookie.NAME, token)) }
            .andExpectError(ErrorCode.INVALID_REFRESH_TOKEN)

        assertTrue(refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId).isEmpty())
    }

    @Test
    fun `이용이 정지된 사람은 다시 로그인하지 못하고 탈퇴한 계정도 되돌리지 않는다`() {
        val providerUserId = UUID.randomUUID().toString()
        val userId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
        assertEquals(CALLBACK_URL, login(providerUserId).redirectedUrl)
        val tokenCount = refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId).size
        ban(userId)

        val response = login(providerUserId)

        assertEquals("$CALLBACK_URL?error=ACCOUNT_SUSPENDED", response.redirectedUrl)
        assertTrue(response.getHeaders("Set-Cookie").isEmpty())
        assertEquals(tokenCount, refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId).size)

        withdrawalService.withdraw(userId)
        assertEquals("$CALLBACK_URL?error=ACCOUNT_SUSPENDED", login(providerUserId).redirectedUrl)
        assertFalse(userRepository.existsByIdAndWithdrawnAtIsNull(userId))
    }

    @Test
    fun `제재 조회는 로그인한 나의 것만 돌려준다`() {
        val suspendedId = newSuspendedUserId()

        mockMvc.get("/api/v1/users/me/sanction").andExpectError(ErrorCode.UNAUTHORIZED)
        mockMvc.get("/api/v1/users/me/sanction") { header("Authorization", "Bearer forged") }
            .andExpectError(ErrorCode.UNAUTHORIZED)
        getSanction(users.newAuthorId()).andExpect {
            status { isOk() }
            jsonPath("$.writeSuspendedUntil") { value(null) }
        }
        assertNotNull(writeSuspendedUntil(suspendedId))
        withdrawalService.withdraw(suspendedId)
        getSanction(suspendedId).andExpectError(ErrorCode.UNAUTHORIZED)
    }

    private fun waitUntilBlocked() {
        val deadline = Instant.now().plusSeconds(10)
        while (countOf("pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'") == 0) {
            check(Instant.now().isBefore(deadline)) { "기다리는 요청이 없습니다." }
            Thread.sleep(20)
        }
    }

    private fun newSuspendedUserId(): Long {
        val userId = users.newAuthorId()
        actions.createPostId(userId)
        repeat(2) { remove(actions.createPostId(userId)) }
        assertEquals(2, levelOf(userId))
        return userId
    }

    private fun ban(userId: Long) =
        insertHidden(actions.createPostId(userId), null, "REMOVED", isSexualOrIllegal = true)

    private fun remove(postId: Long, commentId: Long? = null) = insertHidden(postId, commentId, "REMOVED")

    private fun insertHidden(postId: Long, commentId: Long?, status: String, isSexualOrIllegal: Boolean = false) {
        jdbcTemplate.update(
            """
            insert into hidden_contents (target_type, post_id, comment_id, status, is_sexual_or_illegal)
            values (?, ?, cast(? as bigint), ?, ?)
            """,
            if (commentId == null) "POST" else "COMMENT",
            postId,
            commentId,
            status,
            isSexualOrIllegal
        )
    }

    private fun setHidden(postId: Long, assignment: String) =
        assertEquals(1, jdbcTemplate.update("update hidden_contents set $assignment where post_id = ?", postId))

    private fun setFlagged(postId: Long, assignment: String) =
        assertEquals(1, jdbcTemplate.update("update flagged_contents set $assignment where post_id = ?", postId))

    private fun endWriteSuspension(userId: Long) {
        jdbcTemplate.update(
            "update user_sanctions set write_suspended_until = now() - interval '1 second' where user_id = ?",
            userId
        )
    }

    private fun levelOf(userId: Long): Int? =
        jdbcTemplate.queryForList("select level from user_sanctions where user_id = ?", Int::class.java, userId)
            .firstOrNull()

    private fun usedCheckUnits(userId: Long): Int? =
        jdbcTemplate.queryForObject(
            "select sum(units) from content_check_user_usages where user_id = ?",
            Int::class.java,
            userId
        )

    private fun countOf(from: String): Int? =
        jdbcTemplate.queryForObject("select count(*) from $from", Int::class.java)

    private fun latestPostId(userId: Long): Long =
        assertNotNull(jdbcTemplate.queryForObject("select max(id) from posts where author_id = ?", Long::class.java, userId))

    private fun latestVisiblePostId(userId: Long): Long =
        assertNotNull(
            jdbcTemplate.queryForObject(
                "select max(id) from posts where author_id = ? and hidden_at is null",
                Long::class.java,
                userId
            )
        )

    private fun reactionTypes(userId: Long): List<String> =
        JsonPath.read(actions.getReactions(userId).andReturn().response.contentAsString, "$.items[*].type")

    private fun writeSuspendedUntil(userId: Long): Instant? {
        val body = getSanction(userId).andExpect { status { isOk() } }.andReturn().response.contentAsString
        return JsonPath.read<String?>(body, "$.writeSuspendedUntil")?.let { Instant.parse(it) }
    }

    private fun getSanction(userId: Long): ResultActionsDsl =
        mockMvc.get("/api/v1/users/me/sanction") { users.bearer(this, userId) }

    private fun send(method: HttpMethod, path: String, userId: Long, body: String? = null): ResultActionsDsl =
        mockMvc.request(method, path) {
            users.bearer(this, userId)
            if (body != null) {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }
        }

    private fun login(providerUserId: String): MockHttpServletResponse {
        val response = MockHttpServletResponse()
        val user = DefaultOAuth2User(emptyList(), mapOf("sub" to providerUserId), "sub")
        val token = OAuth2AuthenticationToken(user, emptyList(), "kakao")
        successHandler.onAuthenticationSuccess(MockHttpServletRequest(), response, token)
        return response
    }

    private fun ResultActionsDsl.andExpectError(errorCode: ErrorCode) = andExpect {
        status { isEqualTo(errorCode.status.value()) }
        jsonPath("$.code") { value(errorCode.name) }
    }

    companion object {
        private const val CALLBACK_URL = "http://localhost:8080/login/callback"
    }
}
