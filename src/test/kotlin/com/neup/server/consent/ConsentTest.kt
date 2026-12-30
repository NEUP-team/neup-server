package com.neup.server.consent

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimitProperties
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.post.PostTestUsers
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.WithdrawalService
import com.neup.server.user.findOrCreate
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
import org.springframework.test.web.servlet.put
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ConsentTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val userService: UserService,
    @Autowired private val withdrawalService: WithdrawalService,
    @Autowired private val termsAgreementRepository: TermsAgreementRepository,
    @Autowired private val userConsentRepository: UserConsentRepository,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val rateLimitProperties: RateLimitProperties,
    @Autowired private val transactionTemplate: TransactionTemplate,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `아직 동의하지 않은 사람은 동의가 필요한 상태다`() {
        getConsent(users.newAuthorId()).andExpect {
            status { isOk() }
            jsonPath("$.termsVersion") { value(1) }
            jsonPath("$.isRequired") { value(true) }
            jsonPath("$.termsAgreedAt") { value(null) }
            jsonPath("$.isAnalyticsAgreed") { value(false) }
        }
    }

    @Test
    fun `동의하면 약관 판과 시각, 만 14세 확인, 선택 동의를 저장하고 다른 사람은 그대로다`() {
        val userId = users.newUserId()
        val otherId = users.newUserId()

        agree(userId, isAnalyticsAgreed = true).andExpect {
            status { isOk() }
            jsonPath("$.termsVersion") { value(1) }
            jsonPath("$.isRequired") { value(false) }
            jsonPath("$.termsAgreedAt") { isNotEmpty() }
            jsonPath("$.isAnalyticsAgreed") { value(true) }
        }

        getConsent(userId).andExpect {
            jsonPath("$.isRequired") { value(false) }
            jsonPath("$.termsAgreedAt") { isNotEmpty() }
            jsonPath("$.isAnalyticsAgreed") { value(true) }
        }
        assertEquals(1, countOf("user_terms_agreements where user_id = $userId and terms_version = 1"))
        val consent = consentRow(userId)
        assertNotNull(consent["over_14_confirmed_at"])
        assertEquals(consent["over_14_confirmed_at"], consent["analytics_agreed_at"])
        assertEquals(consent["over_14_confirmed_at"], consent["analytics_decided_at"])
        getConsent(otherId).andExpect { jsonPath("$.isRequired") { value(true) } }
    }

    @Test
    fun `이용 기록에 동의하지 않아도 가입 동의를 할 수 있다`() {
        val userId = users.newUserId()

        agree(userId, isAnalyticsAgreed = false).andExpect {
            status { isOk() }
            jsonPath("$.isRequired") { value(false) }
            jsonPath("$.isAnalyticsAgreed") { value(false) }
        }

        assertNull(consentRow(userId)["analytics_agreed_at"])
    }

    @Test
    fun `같은 판에 다시 동의하면 처음 시각은 그대로이고 선택 동의만 바뀐다`() {
        val userId = users.newUserId()
        agree(userId, isAnalyticsAgreed = false)
        moveToPast(userId)
        val firstAgreedAt = termsAgreedAt(userId)
        val firstConsent = consentRow(userId)

        agree(userId, isAnalyticsAgreed = true).andExpect {
            status { isOk() }
            jsonPath("$.isAnalyticsAgreed") { value(true) }
        }

        assertEquals(firstAgreedAt, termsAgreedAt(userId))
        assertEquals(firstConsent["over_14_confirmed_at"], consentRow(userId)["over_14_confirmed_at"])
        assertEquals(1, countOf("user_terms_agreements where user_id = $userId"))
    }

    @Test
    fun `이용 기록 동의를 나중에 끄고 켤 수 있고, 꺼도 동의했던 시각은 남는다`() {
        val userId = users.newUserId()
        agree(userId, isAnalyticsAgreed = true)
        moveToPast(userId)
        val agreed = consentRow(userId)

        changeAnalytics(userId, true).andExpect { status { isOk() } }
        assertEquals(agreed, consentRow(userId))

        changeAnalytics(userId, false).andExpect {
            status { isOk() }
            jsonPath("$.isRequired") { value(false) }
            jsonPath("$.isAnalyticsAgreed") { value(false) }
        }
        val refused = consentRow(userId)
        assertEquals(agreed["analytics_agreed_at"], refused["analytics_agreed_at"])
        assertEquals(1, countOf("user_consents where user_id = $userId and analytics_decided_at > analytics_agreed_at"))
        getConsent(userId).andExpect { jsonPath("$.isAnalyticsAgreed") { value(false) } }

        changeAnalytics(userId, true).andExpect { jsonPath("$.isAnalyticsAgreed") { value(true) } }
        val agreedAgain = consentRow(userId)
        assertEquals(agreedAgain["analytics_decided_at"], agreedAgain["analytics_agreed_at"])
        assertEquals(agreed["over_14_confirmed_at"], agreedAgain["over_14_confirmed_at"])
    }

    @Test
    fun `가입 동의를 하지 않은 사람은 이용 기록 동의를 켤 수 없고 끄기는 된다`() {
        val userId = users.newUserId()

        changeAnalytics(userId, true).andExpectError(ErrorCode.CONSENT_REQUIRED)
        changeAnalytics(userId, false).andExpect {
            status { isOk() }
            jsonPath("$.isRequired") { value(true) }
            jsonPath("$.isAnalyticsAgreed") { value(false) }
        }

        assertEquals(0, countOf("user_consents where user_id = $userId"))
    }

    @Test
    fun `지금 판이 아닌 약관에 동의하면 409로 응답하고 저장하지 않는다`() {
        val userId = users.newUserId()

        listOf(0, 2, -1).forEach { version ->
            putConsent(userId, body(termsVersion = "$version")).andExpectError(ErrorCode.TERMS_VERSION_MISMATCH)
        }

        assertNothingSaved(userId)
    }

    @Test
    fun `필수 동의가 없거나 값이 빠지거나 잘못되면 400으로 응답하고 저장하지 않는다`() {
        val userId = users.newUserId()
        val invalidBodies = listOf(
            body(isOver14 = "false"),
            body(isTermsAgreed = "false"),
            body(isOver14 = "null"),
            body(isAnalyticsAgreed = "null"),
            body(termsVersion = "null"),
            body(termsVersion = "99999999999"),
            """{"isOver14":true,"isTermsAgreed":true,"isAnalyticsAgreed":true}""",
            """{"termsVersion":1,"isTermsAgreed":true,"isAnalyticsAgreed":true}""",
            """{"termsVersion":1,"isOver14":true,"isAnalyticsAgreed":true}""",
            """{"termsVersion":1,"isOver14":true,"isTermsAgreed":true}""",
            "{}",
            ""
        )

        invalidBodies.forEach { putConsent(userId, it).andExpectError(ErrorCode.INVALID_REQUEST) }

        assertNothingSaved(userId)
    }

    @Test
    fun `이용 기록 동의 값이 빠지면 400으로 응답하고 바꾸지 않는다`() {
        val userId = users.newUserId()
        agree(userId, isAnalyticsAgreed = true)

        listOf("{}", """{"isAgreed":null}""", """{"isAgreed":"글자"}""").forEach {
            putAnalytics(userId, it).andExpectError(ErrorCode.INVALID_REQUEST)
        }

        getConsent(userId).andExpect { jsonPath("$.isAnalyticsAgreed") { value(true) } }
    }

    @Test
    fun `로그인하지 않았거나 토큰이 잘못됐거나 탈퇴한 사람이면 401로 응답한다`() {
        val withdrawnId = users.newUserId()
        withdrawalService.withdraw(withdrawnId)

        mockMvc.get(PATH).andExpectError(ErrorCode.UNAUTHORIZED)
        mockMvc.put(PATH) { json(body()) }.andExpectError(ErrorCode.UNAUTHORIZED)
        mockMvc.put("$PATH/analytics") { json("""{"isAgreed":false}""") }.andExpectError(ErrorCode.UNAUTHORIZED)
        mockMvc.get(PATH) { header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value") }
            .andExpectError(ErrorCode.UNAUTHORIZED)
        mockMvc.put(PATH) {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
            json(body())
        }.andExpectError(ErrorCode.UNAUTHORIZED)

        getConsent(withdrawnId).andExpectError(ErrorCode.UNAUTHORIZED)
        agree(withdrawnId, isAnalyticsAgreed = true).andExpectError(ErrorCode.UNAUTHORIZED)
        changeAnalytics(withdrawnId, false).andExpectError(ErrorCode.UNAUTHORIZED)
        assertNothingSaved(withdrawnId)
    }

    @Test
    fun `동의와 이용 기록 바꾸기를 합쳐 1분에 10번을 넘으면 429로 응답하고 다른 사람은 막지 않는다`() {
        val now = Instant.parse("2026-12-29T03:00:30Z")
        val service = serviceAt(now, termsVersion = 1)
        val userId = users.newUserId()
        inTransaction { service.agree(userId, request(1, isAnalyticsAgreed = true)) }
        repeat(9) { count -> inTransaction { service.changeAnalytics(userId, count % 2 == 1) } }

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, errorOf { service.changeAnalytics(userId, true) })
        assertEquals(ErrorCode.TOO_MANY_REQUESTS, errorOf { service.agree(userId, request(1, isAnalyticsAgreed = true)) })

        assertEquals(false, userConsentRepository.findByUserId(userId)?.isAnalyticsAgreed)
        inTransaction { service.agree(users.newUserId(), request(1, isAnalyticsAgreed = false)) }
    }

    @Test
    fun `약관 판을 올리면 다시 동의가 필요하고 앞 판의 기록과 선택 동의는 남는다`() {
        val userId = users.newUserId()
        agree(userId, isAnalyticsAgreed = true)
        val service = serviceAt(Instant.now(), termsVersion = 2)

        val before = service.getMine(userId)
        assertEquals(ConsentResponse(2, isRequired = true, termsAgreedAt = null, isAnalyticsAgreed = true), before)
        assertEquals(ErrorCode.TERMS_VERSION_MISMATCH, errorOf { service.agree(userId, request(1, isAnalyticsAgreed = true)) })
        inTransaction { service.agree(userId, request(2, isAnalyticsAgreed = true)) }

        assertEquals(false, service.getMine(userId).isRequired)
        assertEquals(2, countOf("user_terms_agreements where user_id = $userId"))
    }

    @Test
    fun `여러 탭에서 동시에 동의해도 모두 성공하고 한 줄만 남는다`() {
        val userId = users.newUserId()

        val statuses = Executors.newFixedThreadPool(5).use { executor ->
            executor.invokeAll(List(5) { Callable { agree(userId, isAnalyticsAgreed = true).andReturn().response.status } })
                .map { it.get() }
        }

        assertEquals(List(5) { 200 }, statuses)
        assertEquals(1, countOf("user_terms_agreements where user_id = $userId"))
        assertEquals(1, countOf("user_consents where user_id = $userId"))
    }

    @Test
    fun `탈퇴한 뒤 되돌리면 동의 기록도 그대로 돌아온다`() {
        val providerUserId = UUID.randomUUID().toString()
        val userId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
        agree(userId, isAnalyticsAgreed = true)
        withdrawalService.withdraw(userId)

        userService.findOrCreate(AuthProvider.KAKAO, providerUserId)

        getConsent(userId).andExpect {
            jsonPath("$.isRequired") { value(false) }
            jsonPath("$.isAnalyticsAgreed") { value(true) }
        }
    }

    // 실제 시계로 세면 도는 중에 1분이 넘어가 실패할 수 있고, 판은 설정값이라 서비스를 직접 만듭니다.
    private fun serviceAt(now: Instant, termsVersion: Int): ConsentService {
        val clock = Clock.fixed(now, ZoneOffset.UTC)
        return ConsentService(
            termsAgreementRepository = termsAgreementRepository,
            userConsentRepository = userConsentRepository,
            userRepository = userRepository,
            rateLimiter = RateLimiter(rateLimitProperties, clock),
            properties = ConsentProperties(termsVersion, maxChangesPerMinute = 10, enforced = false),
            clock = clock
        )
    }

    private fun inTransaction(action: () -> Unit) = transactionTemplate.executeWithoutResult { action() }

    private fun errorOf(action: () -> Unit): ErrorCode? =
        (runCatching { inTransaction(action) }.exceptionOrNull() as? ApiException)?.errorCode

    private fun request(termsVersion: Int, isAnalyticsAgreed: Boolean) =
        ConsentRequest(termsVersion, isOver14 = true, isTermsAgreed = true, isAnalyticsAgreed = isAnalyticsAgreed)

    private fun getConsent(userId: Long) = mockMvc.get(PATH) { users.bearer(this, userId) }

    private fun agree(userId: Long, isAnalyticsAgreed: Boolean) =
        putConsent(userId, body(isAnalyticsAgreed = "$isAnalyticsAgreed"))

    private fun putConsent(userId: Long, body: String) = mockMvc.put(PATH) {
        users.bearer(this, userId)
        json(body)
    }

    private fun changeAnalytics(userId: Long, isAgreed: Boolean) = putAnalytics(userId, """{"isAgreed":$isAgreed}""")

    private fun putAnalytics(userId: Long, body: String) = mockMvc.put("$PATH/analytics") {
        users.bearer(this, userId)
        json(body)
    }

    private fun MockHttpServletRequestDsl.json(body: String) {
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    private fun body(
        termsVersion: String = "1",
        isOver14: String = "true",
        isTermsAgreed: String = "true",
        isAnalyticsAgreed: String = "true"
    ): String =
        """{"termsVersion":$termsVersion,"isOver14":$isOver14,"isTermsAgreed":$isTermsAgreed,"isAnalyticsAgreed":$isAnalyticsAgreed}"""

    private fun moveToPast(userId: Long) {
        jdbcTemplate.update(
            "update user_terms_agreements set agreed_at = agreed_at - interval '1 day' where user_id = ?",
            userId
        )
        jdbcTemplate.update(
            """
            update user_consents
            set over_14_confirmed_at = over_14_confirmed_at - interval '1 day',
                analytics_agreed_at = analytics_agreed_at - interval '1 day',
                analytics_decided_at = analytics_decided_at - interval '1 day'
            where user_id = ?
            """,
            userId
        )
    }

    private fun termsAgreedAt(userId: Long): String =
        JsonPath.read(getConsent(userId).andReturn().response.contentAsString, "$.termsAgreedAt")

    private fun consentRow(userId: Long): Map<String, Any?> =
        jdbcTemplate.queryForMap("select * from user_consents where user_id = ?", userId)

    private fun assertNothingSaved(userId: Long) {
        assertEquals(0, countOf("user_terms_agreements where user_id = $userId"))
        assertEquals(0, countOf("user_consents where user_id = $userId"))
    }

    private fun countOf(from: String): Int? =
        jdbcTemplate.queryForObject("select count(*) from $from", Int::class.java)

    private fun ResultActionsDsl.andExpectError(errorCode: ErrorCode) = andExpect {
        status { isEqualTo(errorCode.status.value()) }
        jsonPath("$.code") { value(errorCode.name) }
    }

    companion object {
        private const val PATH = "/api/v1/users/me/consent"
    }
}
