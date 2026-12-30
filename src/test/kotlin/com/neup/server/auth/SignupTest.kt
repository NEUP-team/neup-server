package com.neup.server.auth

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.common.ErrorCode
import com.neup.server.user.AuthProvider
import com.neup.server.user.SocialAccount
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.WithdrawalService
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// 가입하자마자 로그인 기능을 쓸 수 있는지 함께 보려고, 동의하지 않은 사람 막기를 켭니다.
@SpringBootTest(properties = ["neup.consent.enforced=true"])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class SignupTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val ticketProvider: SignupTicketProvider,
    @Autowired private val properties: AuthProperties,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val withdrawalService: WithdrawalService
) {
    private val account = SocialAccount(AuthProvider.KAKAO, UUID.randomUUID().toString())

    @Test
    fun `가입을 기다리는 사람은 동의할 약관 판을 받고, 받기만 해서는 회원이 되지 않는다`() {
        repeat(2) {
            getPending(ticketProvider.issue(account)).andExpect {
                status { isOk() }
                jsonPath("$.termsVersion") { value(1) }
            }
        }

        assertNull(findUserId())
    }

    @Test
    fun `동의하면 회원과 동의 기록을 만들고 바로 로그인된다`() {
        val response = signUp(ticketProvider.issue(account), body(isAnalyticsAgreed = "true")).andExpect {
            status { isCreated() }
            jsonPath("$.expiresAt") { isNotEmpty() }
        }.andReturn().response

        val userId = assertNotNull(findUserId())
        assertEquals(1, countOf("user_terms_agreements where user_id = $userId and terms_version = 1"))
        assertEquals(1, countOf("user_consents where user_id = $userId and is_analytics_agreed"))
        val accessToken = JsonPath.read<String>(response.contentAsString, "$.accessToken")
        mockMvc.get("/api/v1/users/me") { bearer(accessToken) }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(userId) }
            jsonPath("$.nickname") { isNotEmpty() }
            jsonPath("$.isNicknameConfirmed") { value(false) }
        }
        mockMvc.get("/api/v1/users/me/stats") { bearer(accessToken) }.andExpect { status { isOk() } }

        assertTrue("Max-Age=0" in setCookie(response.getHeaders(HttpHeaders.SET_COOKIE), "signup_ticket"))
        val refreshToken = setCookie(response.getHeaders(HttpHeaders.SET_COOKIE), "refresh_token")
            .substringAfter("=").substringBefore(";")
        mockMvc.post("/api/v1/auth/refresh") { cookie(Cookie(RefreshTokenCookie.NAME, refreshToken)) }
            .andExpect { status { isOk() } }
    }

    @Test
    fun `이용 기록에 동의하지 않아도 가입한다`() {
        signUp(ticketProvider.issue(account)).andExpect { status { isCreated() } }

        assertEquals(1, countOf("user_consents where user_id = ${findUserId()} and not is_analytics_agreed"))
    }

    @Test
    fun `가입 대기 쿠키가 없거나 위조됐거나 만료됐으면 401로 응답하고 쿠키를 비운다`() {
        val past = Clock.fixed(Instant.now().minus(Duration.ofMinutes(11)), ZoneOffset.UTC)
        val expired = SignupTicketProvider(properties, past).issue(account)

        listOf(null, "", "forged.ticket.value", expired).forEach { ticket ->
            getPending(ticket).andExpectError(ErrorCode.SIGNUP_EXPIRED)
            val response = signUp(ticket).andExpectError(ErrorCode.SIGNUP_EXPIRED).andReturn().response
            assertTrue("Max-Age=0" in response.getHeaders(HttpHeaders.SET_COOKIE).single())
        }

        assertNull(findUserId())
    }

    @Test
    fun `필수에 동의하지 않았거나 값이 잘못되면 400, 약관 판이 다르면 409이고 아무것도 남기지 않으며 다시 보낼 수 있다`() {
        val ticket = ticketProvider.issue(account)
        val counts = tableCounts()
        val invalidBodies = listOf(
            body(isOver14 = "false"),
            body(isTermsAgreed = "false"),
            body(isAnalyticsAgreed = "null"),
            body(termsVersion = "null"),
            "{}",
            ""
        )

        invalidBodies.forEach { signUp(ticket, it).andExpectFailureKeepingTicket(ErrorCode.INVALID_REQUEST) }
        listOf("0", "2").forEach {
            signUp(ticket, body(termsVersion = it)).andExpectFailureKeepingTicket(ErrorCode.TERMS_VERSION_MISMATCH)
        }

        assertNull(findUserId())
        assertEquals(counts, tableCounts())
        signUp(ticket).andExpect { status { isCreated() } }
    }

    @Test
    fun `이미 쓴 가입 대기 쿠키로는 다시 가입하거나 로그인할 수 없다`() {
        val ticket = ticketProvider.issue(account)
        signUp(ticket).andExpect { status { isCreated() } }
        val userId = findUserId()

        signUp(ticket, body(isAnalyticsAgreed = "true")).andExpectAlreadySignedUp()

        assertEquals(userId, findUserId())
        assertEquals(1, countOf("refresh_tokens where user_id = $userId"))
        assertEquals(1, countOf("user_consents where user_id = $userId and not is_analytics_agreed"))
    }

    @Test
    fun `탈퇴했거나 이용이 정지된 계정은 가입 대기 쿠키로 되돌리거나 정지를 피할 수 없다`() {
        val ticket = ticketProvider.issue(account)
        signUp(ticket).andExpect { status { isCreated() } }
        val userId = assertNotNull(findUserId())
        withdrawalService.withdraw(userId)

        signUp(ticket).andExpectAlreadySignedUp()
        assertEquals(1, countOf("users where id = $userId and withdrawn_at is not null"))

        jdbcTemplate.update("update users set withdrawn_at = null where id = ?", userId)
        jdbcTemplate.update(
            "insert into user_sanctions (user_id, level, banned_at, updated_at) values (?, 3, now(), now())",
            userId
        )
        signUp(ticket).andExpectAlreadySignedUp()
        assertEquals(0, countOf("refresh_tokens where user_id = $userId"))
    }

    @Test
    fun `여러 탭에서 동시에 가입해도 한 번만 성공하고 회원도 하나다`() {
        val ticket = ticketProvider.issue(account)

        val statuses = Executors.newFixedThreadPool(5).use { executor ->
            executor.invokeAll(List(5) { Callable { signUp(ticket).andReturn().response.status } }).map { it.get() }
        }

        assertEquals(listOf(201, 401, 401, 401, 401), statuses.sorted())
        val userId = findUserId()
        assertEquals(1, countOf("user_terms_agreements where user_id = $userId"))
        assertEquals(1, countOf("refresh_tokens where user_id = $userId"))
    }

    @Test
    fun `가입 대기 쿠키의 값은 로그인한 사람의 토큰으로 쓸 수 없다`() {
        mockMvc.get("/api/v1/users/me") { bearer(ticketProvider.issue(SocialAccount(AuthProvider.KAKAO, "1"))) }
            .andExpectError(ErrorCode.UNAUTHORIZED)
    }

    @Test
    fun `가입한 뒤에는 소셜 로그인으로 그 회원을 찾는다`() {
        signUp(ticketProvider.issue(account)).andExpect { status { isCreated() } }

        assertEquals(findUserId(), userService.findForLogin(account)?.id)
    }

    private fun getPending(ticket: String?): ResultActionsDsl = mockMvc.get(PATH) {
        if (ticket != null) cookie(Cookie(SignupTicketCookie.NAME, ticket))
    }

    private fun signUp(ticket: String?, body: String = body()): ResultActionsDsl = mockMvc.post(PATH) {
        if (ticket != null) cookie(Cookie(SignupTicketCookie.NAME, ticket))
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    private fun MockHttpServletRequestDsl.bearer(token: String) =
        header(HttpHeaders.AUTHORIZATION, "Bearer $token")

    private fun body(
        termsVersion: String = "1",
        isOver14: String = "true",
        isTermsAgreed: String = "true",
        isAnalyticsAgreed: String = "false"
    ): String =
        """{"termsVersion":$termsVersion,"isOver14":$isOver14,"isTermsAgreed":$isTermsAgreed,"isAnalyticsAgreed":$isAnalyticsAgreed}"""

    private fun findUserId(): Long? =
        userRepository.findByProviderAndProviderUserId(account.provider, account.providerUserId)?.id

    private fun tableCounts(): List<Int?> =
        listOf("users", "user_terms_agreements", "user_consents", "refresh_tokens").map { countOf(it) }

    private fun countOf(from: String): Int? =
        jdbcTemplate.queryForObject("select count(*) from $from", Int::class.java)

    private fun setCookie(cookies: List<String>, name: String): String = cookies.single { it.startsWith("$name=") }

    private fun ResultActionsDsl.andExpectError(errorCode: ErrorCode): ResultActionsDsl = andExpect {
        status { isEqualTo(errorCode.status.value()) }
        jsonPath("$.code") { value(errorCode.name) }
    }

    private fun ResultActionsDsl.andExpectFailureKeepingTicket(errorCode: ErrorCode) {
        val response = andExpectError(errorCode).andReturn().response
        assertTrue(response.getHeaders(HttpHeaders.SET_COOKIE).isEmpty())
    }

    private fun ResultActionsDsl.andExpectAlreadySignedUp() {
        val response = andExpectError(ErrorCode.SIGNUP_EXPIRED).andReturn().response
        assertTrue(response.getHeaders(HttpHeaders.SET_COOKIE).none { it.startsWith("refresh_token=") })
    }

    companion object {
        private const val PATH = "/api/v1/auth/signup"
    }
}
