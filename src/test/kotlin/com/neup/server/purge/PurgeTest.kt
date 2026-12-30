package com.neup.server.purge

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.auth.AuthService
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostTestUsers
import com.neup.server.reaction.ReactionTestActions
import com.neup.server.user.AuthProvider
import com.neup.server.user.LoginUser
import com.neup.server.user.SocialAccount
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.WithdrawalService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SpringBootTest(properties = ["neup.purge.enabled=true"])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class PurgeTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val purgeCleanup: PurgeCleanup,
    @Autowired private val purgeService: PurgeService,
    @Autowired private val withdrawalService: WithdrawalService,
    @Autowired private val authService: AuthService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `지운 지 30일이 지난 글만 딸린 기록과 함께 지운다`() {
        val authorId = users.newAuthorId()
        val readerId = users.newAuthorId()
        val expiredId = createPostWithEverything(authorId, readerId)
        val recentId = createPostWithEverything(authorId, readerId)
        val keptId = createPostWithEverything(authorId, readerId)
        deletePost(expiredId, authorId, "30 days 1 minute")
        deletePost(recentId, authorId, "29 days 23 hours")

        purgeCleanup.purgeExpired()

        assertEquals(emptyMap(), rowCountsOfPost(expiredId))
        assertEquals(FULL_POST_ROWS, rowCountsOfPost(recentId))
        assertEquals(FULL_POST_ROWS, rowCountsOfPost(keptId))
        assertTrue(userRepository.existsById(authorId))
        assertTrue(userRepository.existsById(readerId))
    }

    @Test
    fun `탈퇴한 지 7일이 지난 계정과 그 사람의 기록을 모두 지우고 다른 사람의 것은 남긴다`() {
        val leaverId = users.newAuthorId()
        val otherId = users.newAuthorId()
        val leaverPostId = createPostWithEverything(leaverId, otherId)
        val otherPostId = createPostWithEverything(otherId, leaverId)
        actions.sendThanks(otherPostId, users.newAuthorId())
        val keptCommentId = actions.createCommentId(otherPostId, otherId)
        val deletedCommentId = actions.createCommentId(otherPostId, leaverId)
        reportComment(otherPostId, deletedCommentId, users.newUserId())
        actions.deleteComment(otherPostId, deletedCommentId, leaverId)
        val removedCommentId = actions.createCommentId(otherPostId, leaverId)
        hide("COMMENT", otherPostId, removedCommentId, "REMOVED")
        agreeToTerms(leaverId)
        agreeToTerms(otherId)
        withdraw(leaverId, "7 days 1 minute")
        authService.issueRefreshToken(leaverId)

        purgeCleanup.purgeExpired()

        assertFalse(userRepository.existsById(leaverId))
        assertEquals(emptyMap(), rowCountsOfPost(leaverPostId))
        assertEquals(emptyMap(), rowCountsOfUser(leaverId))
        assertEquals(1, count("user_terms_agreements where user_id = $otherId"))
        assertEquals(1, count("user_consents where user_id = $otherId"))
        assertEquals(0, count("hidden_contents where comment_id = $removedCommentId"))
        assertEquals(listOf(keptCommentId), idsOf("post_comments where post_id = $otherPostId"))
        assertEquals(1, count("post_thanks where post_id = $otherPostId"))
        mockMvc.get("/api/v1/posts/$otherPostId").andExpect {
            jsonPath("$.thanksCount") { value(1) }
            jsonPath("$.commentCount") { value(1) }
        }
        assertEquals(1, actions.reactionIds(otherId).size)
    }

    @Test
    fun `탈퇴한 지 7일이 지나지 않은 계정은 지우지 않는다`() {
        val leaverId = users.newAuthorId()
        val postId = createPostWithEverything(leaverId, users.newAuthorId())
        withdraw(leaverId, "6 days 23 hours")

        purgeCleanup.purgeExpired()

        assertTrue(userRepository.existsById(leaverId))
        assertEquals(FULL_POST_ROWS, rowCountsOfPost(postId))
        assertFalse(purgeService.purgeUserIfExpired(leaverId))
    }

    @Test
    fun `지워진 사람이 한 신고는 신고한 사람과 자세한 내용만 비우고 자동 숨김에 그대로 센다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val reporterIds = List(5) { newOldUserId() }
        reporterIds.take(4).forEach { reportPost(postId, it) }
        withdraw(reporterIds.first(), "8 days")

        purgeCleanup.purgeExpired()

        val reports = jdbcTemplate.queryForList("select * from reports where post_id = ? order by id", postId)
        assertEquals(listOf(null) + reporterIds.subList(1, 4), reports.map { it["reporter_id"] })
        assertEquals(listOf(null, DETAIL, DETAIL, DETAIL), reports.map { it["detail"] })
        assertEquals("SPAM", reports.first()["reason"])
        assertTrue(reports.first()["content_snapshot"].toString().contains("뜨개질"))
        reportPost(postId, reporterIds.last())
        mockMvc.get("/api/v1/posts/$postId").andExpect { status { isNotFound() } }
        assertEquals(1, count("hidden_contents where post_id = $postId and report_count = 5"))
    }

    @Test
    fun `숨겨져 확인을 기다리는 글은 확인이 끝난 뒤에 지운다`() {
        val authorId = users.newAuthorId()
        val hiddenPostId = actions.createPostId(authorId)
        val hiddenCommentPostId = actions.createPostId(authorId)
        val commentId = actions.createCommentId(hiddenCommentPostId, users.newAuthorId())
        hide("POST", hiddenPostId, null)
        hide("COMMENT", hiddenCommentPostId, commentId)
        val postIds = listOf(hiddenPostId, hiddenCommentPostId)
        postIds.forEach { deletePost(it, authorId, "60 days") }

        purgeCleanup.purgeExpired()
        postIds.forEach { postId ->
            assertFalse(purgeService.purgePostIfExpired(postId))
            assertEquals(1, count("posts where id = $postId"))
        }

        decide(hiddenPostId, "REMOVED")
        decide(hiddenCommentPostId, "RESTORED")
        purgeCleanup.purgeExpired()
        postIds.forEach { assertEquals(emptyMap(), rowCountsOfPost(it)) }
    }

    @Test
    fun `글이나 댓글이 확인을 기다리는 사람은 계정 전체를 확인이 끝난 뒤에 지운다`() {
        val postLeaverId = users.newAuthorId()
        val hiddenPostId = actions.createPostId(postLeaverId)
        hide("POST", hiddenPostId, null)
        val commentLeaverId = users.newAuthorId()
        val otherPostId = actions.createPostId(users.newAuthorId())
        hide("COMMENT", otherPostId, actions.createCommentId(otherPostId, commentLeaverId))
        val leaverIds = listOf(postLeaverId, commentLeaverId)
        leaverIds.forEach { withdraw(it, "30 days") }

        purgeCleanup.purgeExpired()
        leaverIds.forEach { leaverId ->
            assertFalse(purgeService.purgeUserIfExpired(leaverId))
            assertTrue(userRepository.existsById(leaverId))
        }

        decide(hiddenPostId, "RESTORED")
        decide(otherPostId, "REMOVED")
        purgeCleanup.purgeExpired()
        leaverIds.forEach { assertFalse(userRepository.existsById(it)) }
        assertEquals(0, count("posts where id = $otherPostId and comment_count <> 0"))
    }

    @Test
    fun `7일이 지난 뒤 로그인하면 되돌리지 않고 지운 뒤 새로 가입하게 한다`() {
        val providerUserId = UUID.randomUUID().toString()
        val leaverId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
        val nickname = "n" + UUID.randomUUID().toString().replace("-", "").take(10)
        userService.changeNickname(leaverId, nickname)
        val postId = actions.createPostId(leaverId)
        withdraw(leaverId, "7 days 1 minute")

        assertNull(userService.findForLogin(SocialAccount(AuthProvider.KAKAO, providerUserId)))

        val newId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
        assertNotEquals(leaverId, newId)
        assertFalse(userRepository.existsById(leaverId))
        assertEquals(0, count("posts where id = $postId"))
        assertFalse(userService.getMe(newId).isNicknameConfirmed)
        assertEquals(nickname, userService.changeNickname(users.newUserId(), nickname).nickname)
        assertEquals(LoginUser(newId, isRestored = false), userService.findOrCreate(AuthProvider.KAKAO, providerUserId))
    }

    @Test
    fun `제재받은 사람의 닉네임은 계정이 지워진 뒤에도 막고 누가 썼는지는 남기지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val postOwnerId = users.newAuthorId()
        val commenterId = users.newAuthorId()
        val sanctionedIds = listOf(postOwnerId, commenterId)
        hide("POST", actions.createPostId(postOwnerId), null, "REMOVED")
        hide("COMMENT", postId, actions.createCommentId(postId, commenterId), "REMOVED")
        val nicknames = sanctionedIds.map { assertNotNull(userService.getMe(it).nickname) }
        sanctionedIds.forEach { withdraw(it, "7 days 1 minute") }

        sanctionedIds.forEach { assertTrue(purgeService.purgeUserIfExpired(it)) }

        sanctionedIds.forEach { assertFalse(userRepository.existsById(it)) }
        nicknames.forEach { nickname ->
            val error = assertFailsWith<ApiException> { userService.changeNickname(users.newUserId(), nickname) }
            assertEquals(ErrorCode.NICKNAME_DUPLICATED, error.errorCode)
            val columns = jdbcTemplate.queryForMap("select * from blocked_nicknames where nickname = ?", nickname).keys
            assertEquals(setOf("id", "nickname", "violated_rule", "is_allowed", "created_at"), columns)
        }
    }

    @Test
    fun `7일이 지나지 않았거나 확인을 기다리는 동안 로그인하면 되돌린다`() {
        val recentId = UUID.randomUUID().toString()
        val inReviewId = UUID.randomUUID().toString()
        val recentLeaverId = userService.findOrCreate(AuthProvider.GOOGLE, recentId).id
        val inReviewLeaverId = userService.findOrCreate(AuthProvider.GOOGLE, inReviewId).id
        hide("POST", actions.createPostId(inReviewLeaverId), null)
        withdraw(recentLeaverId, "6 days 23 hours")
        withdraw(inReviewLeaverId, "20 days")

        assertEquals(LoginUser(recentLeaverId, isRestored = true), userService.findOrCreate(AuthProvider.GOOGLE, recentId))
        assertEquals(LoginUser(inReviewLeaverId, isRestored = true), userService.findOrCreate(AuthProvider.GOOGLE, inReviewId))

        listOf(recentLeaverId, inReviewLeaverId).forEach {
            assertTrue(userRepository.existsByIdAndWithdrawnAtIsNull(it))
        }
    }

    @Test
    fun `지우는 중에 여러 번 로그인해도 실패하지 않고 새 계정 하나만 생긴다`() {
        repeat(10) {
            val providerUserId = UUID.randomUUID().toString()
            val leaverId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
            actions.createPostId(leaverId)
            withdraw(leaverId, "8 days")
            val login = {
                val user = userService.findOrCreate(AuthProvider.KAKAO, providerUserId)
                authService.issueRefreshToken(user.id)
                assertFalse(user.isRestored)
                user.id
            }

            val results = runTogether(listOf({ purgeService.purgeUserIfExpired(leaverId) }, login, login))

            val loginIds = results.drop(1).map { it.getOrThrow() }.toSet()
            assertTrue(results.first().isSuccess)
            assertEquals(1, loginIds.size)
            assertNotEquals<Any?>(leaverId, loginIds.single())
        }
    }

    @Test
    fun `서로의 글에 반응한 사람들을 지우면서 다른 사람이 탈퇴해도 멈추지 않고 수가 맞는다`() {
        repeat(5) {
            val leaverIds = List(3) { users.newAuthorId() }
            val withdrawingId = users.newAuthorId()
            val stayerPostId = actions.createPostId(users.newAuthorId())
            val postIds = leaverIds.map { actions.createPostId(it) } + stayerPostId
            (leaverIds + withdrawingId).forEach { userId ->
                postIds.forEach { postId ->
                    actions.sendThanks(postId, userId)
                    actions.createCommentId(postId, userId)
                }
            }
            leaverIds.forEach { withdraw(it, "8 days") }

            val purges = leaverIds.map { leaverId -> { purgeService.purgeUserIfExpired(leaverId) } }
            val results = runTogether(purges + { withdrawalService.withdraw(withdrawingId) })

            results.forEach { it.getOrThrow() }
            leaverIds.forEach { assertFalse(userRepository.existsById(it)) }
            assertEquals(1, count("posts where id = $stayerPostId and thanks_count = 0 and comment_count = 0"))
        }
    }

    private fun createPostWithEverything(authorId: Long, readerId: Long): Long {
        val postId = actions.createPostId(authorId)
        actions.sendThanks(postId, readerId)
        val commentId = actions.createCommentId(postId, readerId)
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, readerId) }
        reportPost(postId, readerId)
        reportComment(postId, commentId, authorId)
        return postId
    }

    private fun rowCountsOfPost(postId: Long): Map<String, Int> =
        (POST_TABLES.associateWith { count("$it where post_id = $postId") } + ("posts" to count("posts where id = $postId")))
            .filterValues { it > 0 }

    private fun rowCountsOfUser(userId: Long): Map<String, Int> =
        USER_COLUMNS.associate { (table, column) -> "$table.$column" to count("$table where $column = $userId") }
            .filterValues { it > 0 }

    private fun count(from: String): Int =
        jdbcTemplate.queryForObject("select count(*) from $from", Int::class.java) ?: 0

    private fun idsOf(from: String): List<Long> =
        jdbcTemplate.queryForList("select id from $from order by id", Long::class.java).filterNotNull()

    private fun deletePost(postId: Long, authorId: Long, ago: String) {
        mockMvc.delete("/api/v1/posts/$postId") { users.bearer(this, authorId) }.andExpect {
            status { isNoContent() }
        }
        jdbcTemplate.update("update posts set deleted_at = now() - cast(? as interval) where id = ?", ago, postId)
    }

    private fun withdraw(userId: Long, ago: String) {
        withdrawalService.withdraw(userId)
        jdbcTemplate.update("update users set withdrawn_at = now() - cast(? as interval) where id = ?", ago, userId)
    }

    private fun agreeToTerms(userId: Long) {
        mockMvc.put("/api/v1/users/me/consent") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"termsVersion":1,"isOver14":true,"isTermsAgreed":true,"isAnalyticsAgreed":true}"""
        }.andExpect { status { isOk() } }
    }

    private fun hide(targetType: String, postId: Long, commentId: Long?, status: String = "HIDDEN") {
        jdbcTemplate.update(
            """
            insert into hidden_contents (target_type, post_id, comment_id, status, violated_rule)
            values (?, ?, cast(? as bigint), ?, 'SPAM')
            """,
            targetType,
            postId,
            commentId,
            status
        )
    }

    private fun decide(postId: Long, status: String) {
        jdbcTemplate.update("update hidden_contents set status = ?, violated_rule = 'SPAM' where post_id = ?", status, postId)
    }

    private fun reportPost(postId: Long, reporterId: Long) = report("/api/v1/posts/$postId/reports", reporterId)

    private fun reportComment(postId: Long, commentId: Long, reporterId: Long) =
        report("/api/v1/posts/$postId/comments/$commentId/reports", reporterId)

    private fun report(path: String, reporterId: Long) {
        mockMvc.post(path) {
            users.bearer(this, reporterId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"reason":"SPAM","detail":"$DETAIL"}"""
        }.andExpect { status { isNoContent() } }
    }

    private fun newOldUserId(): Long {
        val userId = users.newUserId()
        jdbcTemplate.update("update users set created_at = now() - interval '2 days' where id = ?", userId)
        return userId
    }

    private fun runTogether(tasks: List<() -> Any?>): List<Result<Any?>> =
        Executors.newFixedThreadPool(tasks.size).use { executor ->
            executor.invokeAll(tasks.map { task -> Callable { runCatching { task() } } })
                .map { it.get(30, TimeUnit.SECONDS) }
        }

    companion object {
        private const val DETAIL = "자세한 내용"
        private val POST_TABLES = listOf(
            "post_guides", "post_hooks", "post_thanks", "post_comments", "post_bookmarks", "reactions", "reports"
        )
        private val FULL_POST_ROWS = mapOf(
            "post_guides" to 2,
            "post_hooks" to 2,
            "post_thanks" to 1,
            "post_comments" to 1,
            "post_bookmarks" to 1,
            "reactions" to 2,
            "reports" to 2,
            "posts" to 1
        )
        private val USER_COLUMNS = listOf(
            "refresh_tokens" to "user_id",
            "posts" to "author_id",
            "post_thanks" to "user_id",
            "post_comments" to "author_id",
            "post_bookmarks" to "user_id",
            "reactions" to "recipient_id",
            "reactions" to "actor_id",
            "reports" to "reporter_id",
            "reports" to "target_user_id",
            "hidden_contents" to "target_user_id",
            "user_terms_agreements" to "user_id",
            "user_consents" to "user_id",
            "blocked_content_counts" to "user_id",
            "flagged_users" to "user_id"
        )
    }
}
