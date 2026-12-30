package com.neup.server.user

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostTestUsers
import com.neup.server.reaction.ReactionTestActions
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class NicknameChangeTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val withdrawalService: WithdrawalService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @Test
    fun `처음 정한 뒤 한 번은 바로 바꿀 수 있고, 그 뒤 30일 동안은 바꿀 수 없다`() {
        val userId = users.newUserId()
        changeNickname(userId, uniqueNickname()).andExpectChangeableNow()
        val nickname = uniqueNickname()

        val changed = changeNickname(userId, nickname).andExpect { status { isOk() } }

        val changeableAt = assertNotNull(changeableAtOf(changed))
        val remaining = Duration.between(Instant.now(), changeableAt)
        assertTrue(remaining in Duration.ofDays(30).minusMinutes(1)..Duration.ofDays(30))
        assertNotNull(changeableAtOf(getMe(userId)))
        changeNickname(userId, uniqueNickname()).andExpectError(ErrorCode.NICKNAME_CHANGE_LIMITED)
        assertEquals(nickname, nicknameOf(userId))
    }

    @Test
    fun `바꾼 지 30일이 되면 다시 바꿀 수 있다`() {
        val userId = newChangedUserId()

        setChangedAgo(userId, "29 days 23 hours 59 minutes")
        assertNotNull(changeableAtOf(getMe(userId)))
        changeNickname(userId, uniqueNickname()).andExpectError(ErrorCode.NICKNAME_CHANGE_LIMITED)

        setChangedAgo(userId, "30 days")
        getMe(userId).andExpectChangeableNow()
        changeNickname(userId, uniqueNickname()).andExpect { status { isOk() } }
        changeNickname(userId, uniqueNickname()).andExpectError(ErrorCode.NICKNAME_CHANGE_LIMITED)
    }

    @Test
    fun `지금 닉네임을 그대로 보내면 바꾼 것으로 세지 않고, 바꿀 수 없는 동안에도 성공한다`() {
        val userId = users.newAuthorId()
        val nickname = nicknameOf(userId)

        changeNickname(userId, nickname).andExpectChangeableNow()

        val changedNickname = uniqueNickname()
        changeNickname(userId, changedNickname).andExpect { status { isOk() } }
        setChangedAgo(userId, "10 days")
        val changeableAt = changeableAtOf(getMe(userId))
        assertEquals(changeableAt, changeableAtOf(changeNickname(userId, changedNickname)))
    }

    @Test
    fun `대소문자만 바꿔도 바꾼 것으로 센다`() {
        val userId = users.newAuthorId()
        val nickname = nicknameOf(userId).uppercase()

        val changed = changeNickname(userId, nickname)

        assertNotNull(changeableAtOf(changed))
        assertEquals(nickname, nicknameOf(userId))
    }

    @Test
    fun `저장하지 못하면 바꾼 것으로 세지 않는다`() {
        val userId = users.newAuthorId()
        val takenNickname = nicknameOf(users.newAuthorId())

        changeNickname(userId, takenNickname).andExpectError(ErrorCode.NICKNAME_DUPLICATED)
        changeNickname(userId, "늪 지기").andExpectError(ErrorCode.INVALID_REQUEST)

        getMe(userId).andExpectChangeableNow()
        changeNickname(userId, uniqueNickname()).andExpect { status { isOk() } }
    }

    @Test
    fun `닉네임 없이 가입한 계정이 처음 정하는 것도 세지 않는다`() {
        val userId = users.newUserIdWithoutNickname(userRepository)

        changeNickname(userId, uniqueNickname()).andExpectChangeableNow()
    }

    @Test
    fun `막기 전부터 쓰던 운영자 같은 닉네임은 그대로 저장할 수 있지만 대소문자도 바꿀 수 없다`() {
        val userId = users.newAuthorId()
        val nickname = "neupadmin"
        jdbcTemplate.update("update users set nickname = ? where id = ?", nickname, userId)

        changeNickname(userId, nickname).andExpectChangeableNow()
        changeNickname(userId, "NeupAdmin").andExpectError(ErrorCode.CONTENT_NOT_ALLOWED)
        assertEquals(nickname, nicknameOf(userId))
        getMe(userId).andExpectChangeableNow()
    }

    @Test
    fun `동시에 여러 닉네임으로 바꿔도 한 번만 바뀐다`() {
        val userId = users.newAuthorId()
        val tasks = List(8) { Callable { runCatching { userService.changeNickname(userId, uniqueNickname()) } } }

        val results = Executors.newFixedThreadPool(8).use { executor -> executor.invokeAll(tasks).map { it.get() } }

        assertEquals(1, results.count { it.isSuccess })
        val errorCodes = results.mapNotNull { it.exceptionOrNull() }.map { (it as? ApiException)?.errorCode }
        assertEquals(List(7) { ErrorCode.NICKNAME_CHANGE_LIMITED }, errorCodes)
    }

    @Test
    fun `탈퇴했다가 돌아와도 바꿀 수 있는 때는 그대로다`() {
        val userId = newChangedUserId()
        val changeableAt = changeableAtOf(getMe(userId))

        withdrawalService.withdraw(userId)
        withdrawalService.restore(userId)

        assertEquals(changeableAt, changeableAtOf(getMe(userId)))
    }

    @Test
    fun `제재받은 사람이 놓은 닉네임은 운영자가 허용할 때까지 본인도 다른 사람도 쓸 수 없다`() {
        val userId = users.newAuthorId()
        val nickname = nicknameOf(userId)
        sanction(userId)
        changeNickname(userId, uniqueNickname()).andExpect { status { isOk() } }
        setChangedAgo(userId, "30 days")

        changeNickname(userId, nickname).andExpectError(ErrorCode.NICKNAME_DUPLICATED)
        changeNickname(users.newUserId(), nickname).andExpectError(ErrorCode.NICKNAME_DUPLICATED)
        changeNickname(users.newAuthorId(), nickname.uppercase()).andExpectError(ErrorCode.NICKNAME_DUPLICATED)
        assertEquals("SPAM", blockedRuleOf(nickname))

        allow(nickname)
        changeNickname(users.newUserId(), nickname.uppercase()).andExpect { status { isOk() } }
    }

    @Test
    fun `제재받지 않았거나 제재가 취소된 사람이 놓은 닉네임은 다른 사람이 쓸 수 있다`() {
        val userId = users.newAuthorId()
        val canceledUserId = users.newAuthorId()
        sanction(canceledUserId)
        jdbcTemplate.update("update user_violations set canceled_at = now() where user_id = ?", canceledUserId)

        listOf(userId, canceledUserId).forEach { id ->
            val nickname = nicknameOf(id)
            changeNickname(id, uniqueNickname()).andExpect { status { isOk() } }
            changeNickname(users.newUserId(), nickname).andExpect { status { isOk() } }
        }
    }

    @Test
    fun `제재받은 사람은 지금 닉네임을 계속 쓰고 대소문자도 바꿀 수 있다`() {
        val userId = users.newAuthorId()
        val nickname = nicknameOf(userId)
        sanction(userId)

        changeNickname(userId, nickname).andExpect { status { isOk() } }
        changeNickname(userId, nickname.uppercase()).andExpect { status { isOk() } }
        assertNull(blockedRuleOf(nickname))

        insertBlocked(nickname)
        setChangedAgo(userId, "30 days")
        changeNickname(userId, nickname).andExpect { status { isOk() } }
    }

    @Test
    fun `허용한 닉네임을 새로 쓴 사람이 제재받고 놓으면 다시 막는다`() {
        val userId = users.newAuthorId()
        val nickname = nicknameOf(userId)
        insertBlocked(nickname)
        allow(nickname)
        sanction(userId)

        changeNickname(userId, uniqueNickname()).andExpect { status { isOk() } }

        changeNickname(users.newUserId(), nickname).andExpectError(ErrorCode.NICKNAME_DUPLICATED)
        assertEquals("SPAM", blockedRuleOf(nickname))
    }

    private fun newChangedUserId(): Long {
        val userId = users.newAuthorId()
        changeNickname(userId, uniqueNickname()).andExpect { status { isOk() } }
        return userId
    }

    private fun sanction(userId: Long) {
        jdbcTemplate.update(
            """
            insert into hidden_contents (target_type, post_id, status, violated_rule)
            values ('POST', ?, 'REMOVED', 'SPAM')
            """,
            actions.createPostId(userId)
        )
    }

    private fun insertBlocked(nickname: String) =
        jdbcTemplate.update("insert into blocked_nicknames (nickname) values (?)", nickname)

    private fun allow(nickname: String) =
        assertEquals(
            1,
            jdbcTemplate.update(
                "update blocked_nicknames set is_allowed = true where lower(nickname) = lower(?)",
                nickname
            )
        )

    private fun blockedRuleOf(nickname: String): String? =
        jdbcTemplate.queryForList(
            "select violated_rule from blocked_nicknames where nickname = ?",
            String::class.java,
            nickname
        ).firstOrNull()

    private fun setChangedAgo(userId: Long, interval: String) {
        jdbcTemplate.update(
            "update users set nickname_changed_at = now() - cast(? as interval) where id = ?",
            interval,
            userId
        )
    }

    private fun nicknameOf(userId: Long): String = assertNotNull(userService.getMe(userId).nickname)

    private fun getMe(userId: Long): ResultActionsDsl =
        mockMvc.get("/api/v1/users/me") { users.bearer(this, userId) }

    private fun changeNickname(userId: Long, nickname: String): ResultActionsDsl =
        mockMvc.patch("/api/v1/users/me") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"nickname":"$nickname"}"""
        }

    private fun changeableAtOf(result: ResultActionsDsl): Instant? =
        JsonPath.read<String?>(result.andReturn().response.contentAsString, "$.nicknameChangeableAt")
            ?.let { Instant.parse(it) }

    private fun ResultActionsDsl.andExpectChangeableNow() = andExpect {
        status { isOk() }
        jsonPath("$.nicknameChangeableAt") { value(null) }
    }

    private fun ResultActionsDsl.andExpectError(errorCode: ErrorCode) = andExpect {
        status { isEqualTo(errorCode.status.value()) }
        jsonPath("$.code") { value(errorCode.name) }
    }

    private fun uniqueNickname(): String = "n" + UUID.randomUUID().toString().replace("-", "").take(10)
}
