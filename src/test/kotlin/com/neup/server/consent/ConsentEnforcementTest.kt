package com.neup.server.consent

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.auth.ApiListTest
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostTestUsers
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import com.neup.server.user.WithdrawalService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.net.URI
import java.util.UUID
import kotlin.test.assertEquals

// 약관이 바뀐 뒤를 함께 확인하려고 지금 판을 2로 둡니다.
@SpringBootTest(properties = ["neup.consent.enforced=true", "neup.consent.terms-version=2"])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ConsentEnforcementTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val userService: UserService,
    @Autowired private val withdrawalService: WithdrawalService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `동의하지 않은 사람에게는 정해 둔 것만 열고 나머지 로그인 기능을 모두 막는다`() {
        val apis = ApiListTest.PUBLIC_APIS + ApiListTest.LOGIN_REQUIRED_APIS

        val blockedApis = apis.filter { api ->
            val (method, pattern) = api.split(" ")
            val path = pattern.replace(Regex("\\{[^}]+}"), "1")
            isBlocked(send(HttpMethod.valueOf(method), path, users.newUserId()))
        }

        assertEquals(ApiListTest.LOGIN_REQUIRED_APIS - OPEN_APIS, blockedApis.toSet())
    }

    @Test
    fun `동의하지 않고 나간 사람은 다시 와도 막히고 저장되는 것이 없다`() {
        val userId = users.newAuthorId()

        repeat(2) { users.createPost(userId).andExpectError(ErrorCode.CONSENT_REQUIRED) }

        assertEquals(0, countOf("posts where author_id = $userId"))
        send(HttpMethod.GET, ME, userId).andExpect { status { isOk() } }
        send(HttpMethod.GET, CONSENT, userId).andExpect {
            status { isOk() }
            jsonPath("$.isRequired") { value(true) }
        }
        send(HttpMethod.GET, "/api/v1/posts", userId).andExpect { status { isOk() } }
    }

    @Test
    fun `필수만 동의해도 같은 토큰으로 바로 쓸 수 있다`() {
        assertCanUseAfterAgreeing(isAnalyticsAgreed = false)
    }

    @Test
    fun `필수와 선택에 모두 동의하면 바로 쓸 수 있다`() {
        assertCanUseAfterAgreeing(isAnalyticsAgreed = true)
    }

    @Test
    fun `이용 기록 동의를 꺼도 막히지 않는다`() {
        val userId = users.newAuthorId()
        agree(userId, isAnalyticsAgreed = true)

        send(HttpMethod.PUT, "$CONSENT/analytics", userId, """{"isAgreed":false}""").andExpect { status { isOk() } }

        users.createPost(userId).andExpect { status { isCreated() } }
    }

    @Test
    fun `필수 가운데 하나라도 빠진 동의를 보내면 계속 막힌다`() {
        val userId = users.newAuthorId()

        send(HttpMethod.PUT, CONSENT, userId, body(isOver14 = false)).andExpectError(ErrorCode.INVALID_REQUEST)
        send(HttpMethod.PUT, CONSENT, userId, body(isTermsAgreed = false)).andExpectError(ErrorCode.INVALID_REQUEST)
        send(HttpMethod.PUT, "$CONSENT/analytics", userId, """{"isAgreed":true}""")
            .andExpectError(ErrorCode.CONSENT_REQUIRED)

        users.createPost(userId).andExpectError(ErrorCode.CONSENT_REQUIRED)
    }

    @Test
    fun `동의 칸이 생기기 전에 가입해 글이 있는 회원도 동의해야 쓸 수 있고 글은 그대로 보인다`() {
        val userId = users.newAuthorId()
        agree(userId)
        val location = users.createPost(userId).andReturn().response.getHeader(HttpHeaders.LOCATION).orEmpty()
        jdbcTemplate.update("delete from user_terms_agreements where user_id = ?", userId)
        jdbcTemplate.update("delete from user_consents where user_id = ?", userId)

        send(HttpMethod.DELETE, location, userId).andExpectError(ErrorCode.CONSENT_REQUIRED)
        send(HttpMethod.GET, "$ME/posts", userId).andExpectError(ErrorCode.CONSENT_REQUIRED)
        send(HttpMethod.GET, location, userId).andExpect { status { isOk() } }

        agree(userId)
        send(HttpMethod.GET, "$ME/posts", userId).andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
        }
        send(HttpMethod.DELETE, location, userId).andExpect { status { isNoContent() } }
    }

    @Test
    fun `약관이 바뀌면 앞 판에 동의한 회원도 새 판에 동의할 때까지 막힌다`() {
        val userId = users.newAuthorId()
        agree(userId)
        jdbcTemplate.update("update user_terms_agreements set terms_version = 1 where user_id = ?", userId)

        users.createPost(userId).andExpectError(ErrorCode.CONSENT_REQUIRED)
        send(HttpMethod.PUT, CONSENT, userId, body(termsVersion = 1)).andExpectError(ErrorCode.TERMS_VERSION_MISMATCH)
        users.createPost(userId).andExpectError(ErrorCode.CONSENT_REQUIRED)

        agree(userId)
        users.createPost(userId).andExpect { status { isCreated() } }
    }

    @Test
    fun `다른 사람의 동의로 풀리지 않는다`() {
        agree(users.newUserId())

        users.createPost(users.newAuthorId()).andExpectError(ErrorCode.CONSENT_REQUIRED)
    }

    @Test
    fun `주소나 방식을 다르게 적어도 막는다`() {
        val userId = users.newUserId()

        listOf("/api/v1/users/%6De/posts", "/api/v1/users/m%65/stats", "/api/v1/%75sers/me/reactions").forEach {
            send(HttpMethod.GET, it, userId).andExpectError(ErrorCode.CONSENT_REQUIRED)
        }
        // HEAD는 본문이 없어 상태만 봅니다.
        send(HttpMethod.HEAD, "$ME/posts", userId).andExpect { status { isForbidden() } }
        send(HttpMethod.DELETE, "$CONSENT/analytics", userId).andExpectError(ErrorCode.CONSENT_REQUIRED)
        send(HttpMethod.POST, "$ME/reactions/seen", userId).andExpectError(ErrorCode.CONSENT_REQUIRED)
    }

    @Test
    fun `동의하지 않고도 탈퇴할 수 있고, 그 뒤에는 동의가 아니라 로그인을 요구한다`() {
        val userId = users.newAuthorId()

        send(HttpMethod.DELETE, ME, userId).andExpect { status { isNoContent() } }

        users.createPost(userId).andExpectError(ErrorCode.UNAUTHORIZED)
    }

    @Test
    fun `탈퇴한 뒤 되돌린 사람은 전에 동의했으면 그대로 쓸 수 있다`() {
        val providerUserId = UUID.randomUUID().toString()
        val userId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
        agree(userId)
        withdrawalService.withdraw(userId)

        userService.findOrCreate(AuthProvider.KAKAO, providerUserId)

        send(HttpMethod.GET, "$ME/stats", userId).andExpect { status { isOk() } }
    }

    @Test
    fun `로그인하지 않았거나 토큰이 잘못됐거나 없는 사람이면 401로 응답한다`() {
        mockMvc.request(HttpMethod.POST, "/api/v1/posts") { json(PostTestUsers.VALID_POST) }
            .andExpectError(ErrorCode.UNAUTHORIZED)
        mockMvc.request(HttpMethod.POST, "/api/v1/posts") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
            json(PostTestUsers.VALID_POST)
        }.andExpectError(ErrorCode.UNAUTHORIZED)
        users.createPost(Long.MAX_VALUE).andExpectError(ErrorCode.UNAUTHORIZED)
    }

    @Test
    fun `이용이 정지된 사람에게는 동의보다 정지를 먼저 알린다`() {
        val userId = users.newAuthorId()
        jdbcTemplate.update("insert into user_sanctions (user_id, level, banned_at, updated_at) values (?, 3, now(), now())", userId)

        users.createPost(userId).andExpectError(ErrorCode.ACCOUNT_SUSPENDED)
    }

    private fun assertCanUseAfterAgreeing(isAnalyticsAgreed: Boolean) {
        val userId = users.newAuthorId()
        users.createPost(userId).andExpectError(ErrorCode.CONSENT_REQUIRED)

        agree(userId, isAnalyticsAgreed)

        users.createPost(userId).andExpect { status { isCreated() } }
        send(HttpMethod.GET, "$ME/stats", userId).andExpect { status { isOk() } }
        send(HttpMethod.GET, CONSENT, userId).andExpect { jsonPath("$.isAnalyticsAgreed") { value(isAnalyticsAgreed) } }
    }

    private fun agree(userId: Long, isAnalyticsAgreed: Boolean = false) {
        send(HttpMethod.PUT, CONSENT, userId, body(isAnalyticsAgreed = isAnalyticsAgreed)).andExpect { status { isOk() } }
    }

    private fun body(
        termsVersion: Int = 2,
        isOver14: Boolean = true,
        isTermsAgreed: Boolean = true,
        isAnalyticsAgreed: Boolean = false
    ): String =
        """{"termsVersion":$termsVersion,"isOver14":$isOver14,"isTermsAgreed":$isTermsAgreed,"isAnalyticsAgreed":$isAnalyticsAgreed}"""

    // 주소에 적은 %가 다시 인코딩되지 않게 URI로 보냅니다.
    private fun send(method: HttpMethod, path: String, userId: Long, body: String? = null): ResultActionsDsl =
        mockMvc.request(method, URI.create(path)) {
            users.bearer(this, userId)
            if (body != null) json(body)
        }

    private fun MockHttpServletRequestDsl.json(body: String) {
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    private fun isBlocked(result: ResultActionsDsl): Boolean {
        val response = result.andReturn().response
        return response.status == 403 && "\"CONSENT_REQUIRED\"" in response.contentAsString
    }

    private fun countOf(from: String): Int? =
        jdbcTemplate.queryForObject("select count(*) from $from", Int::class.java)

    private fun ResultActionsDsl.andExpectError(errorCode: ErrorCode) = andExpect {
        status { isEqualTo(errorCode.status.value()) }
        jsonPath("$.code") { value(errorCode.name) }
    }

    companion object {
        private const val ME = "/api/v1/users/me"
        private const val CONSENT = "$ME/consent"

        private val OPEN_APIS = setOf("GET $ME", "DELETE $ME", "GET $CONSENT", "PUT $CONSENT", "PUT $CONSENT/analytics")
    }
}
