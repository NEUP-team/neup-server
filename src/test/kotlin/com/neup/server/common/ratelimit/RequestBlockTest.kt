package com.neup.server.common.ratelimit

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.common.proxy.TrustedProxyFilter
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpHeaders
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@SpringBootTest(
    properties = [
        "neup.rate-limit.read-per-minute=2",
        "neup.request-block.rejection-threshold=3",
        "neup.request-block.refresh-interval=0s",
        "neup.proxy.secret=test-proxy-secret-at-least-32-bytes-long"
    ]
)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class RequestBlockTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val accessTokenProvider: AccessTokenProvider,
    @Autowired private val requestBlockService: RequestBlockService
) {

    @BeforeEach
    fun clearBlocks() {
        jdbcTemplate.update("delete from request_blocks")
    }

    @Test
    fun `한도를 계속 넘긴 IP는 하루 동안 막고 표에 남긴다`() {
        val ip = "198.51.100.1"
        exceedLimit(ip)
        val response = send(ip)
        assertEquals(429, response.status)
        assertTrue(response.contentAsString.contains("TOO_MANY_REQUESTS"))
        assertTrue(retryAfter(response) > SECONDS_PER_DAY - 60)
        assertEquals(listOf("BLOCK"), actionsOf("IP", ip))
    }

    @Test
    fun `한도를 조금 넘긴 IP는 하루 차단하지 않는다`() {
        val ip = "198.51.100.2"
        repeat(4) { send(ip) }
        assertTrue(retryAfter(send(ip, path = "/api/v1/unknown")) <= 60)
        assertEquals(200, send("198.51.100.3").status)
    }

    @Test
    fun `막힌 IP가 있어도 다른 IP는 그대로 쓴다`() {
        exceedLimit("198.51.100.4")
        assertEquals(200, send("198.51.100.5").status)
    }

    @Test
    fun `운영자가 줄을 지우면 하루가 지나지 않아도 풀린다`() {
        val ip = "198.51.100.6"
        insert("IP", ip)
        assertEquals(429, send(ip).status)
        jdbcTemplate.update("delete from request_blocks where target = ?", ip)
        assertEquals(200, send(ip).status)
    }

    @Test
    fun `운영자가 끝나는 시각을 앞당기면 풀린다`() {
        val ip = "198.51.100.7"
        insert("IP", ip)
        assertEquals(429, send(ip).status)
        jdbcTemplate.update("update request_blocks set expires_at = now() - interval '1 second' where target = ?", ip)
        assertEquals(200, send(ip).status)
    }

    @Test
    fun `끝나는 시각을 비우면 계속 막는다`() {
        val ip = "198.51.100.8"
        insert("IP", ip)
        jdbcTemplate.update("update request_blocks set expires_at = null where target = ?", ip)
        assertEquals(429, send(ip).status)
    }

    @Test
    fun `ALLOW로 정한 IP는 1분 한도만 걸리고 하루 차단하지 않는다`() {
        val ip = "198.51.100.9"
        insert("IP", ip, action = "ALLOW")
        exceedLimit(ip)
        val response = send(ip)
        assertEquals(429, response.status)
        assertTrue(retryAfter(response) <= 60)
        assertEquals(listOf("ALLOW"), actionsOf("IP", ip))
    }

    @Test
    fun `자동 차단은 운영자가 정한 유효한 줄을 덮어쓰지 않고 끝난 줄은 다시 막는다`() {
        val target = BlockTarget(BlockTargetType.IP, "198.51.100.10")
        insert("IP", target.value, action = "ALLOW")
        assertEquals(false, requestBlockService.block(target))
        assertEquals(listOf("ALLOW"), actionsOf("IP", target.value))
        jdbcTemplate.update("update request_blocks set expires_at = now() - interval '1 second'")
        assertEquals(true, requestBlockService.block(target))
        assertEquals(listOf("BLOCK"), actionsOf("IP", target.value))
    }

    @Test
    fun `IP를 바꿔 가며 보내는 계정은 계정으로 막는다`() {
        val token = accessTokenProvider.issue(900_001).value
        repeat(5) { send("198.51.101.$it", token = token) }
        val response = send("198.51.101.100", token = token)
        assertEquals(429, response.status)
        assertTrue(retryAfter(response) > SECONDS_PER_DAY - 60)
        assertEquals(listOf("BLOCK"), actionsOf("USER", "900001"))
        assertEquals(200, send("198.51.101.100", token = accessTokenProvider.issue(900_002).value).status)
    }

    @Test
    fun `꾸민 토큰으로는 다른 사람의 계정을 막을 수 없다`() {
        val token = accessTokenProvider.issue(900_003).value
        val forged = token.substringBeforeLast(".") + ".forged"
        repeat(8) { assertEquals(401, send("198.51.102.$it", token = forged).status) }
        assertEquals(emptyList(), actionsOf("USER", "900003"))
    }

    @Test
    fun `내부 주소는 1분 한도만 걸리고 하루 차단하지 않는다`() {
        listOf("127.0.0.1", "10.0.0.1", "169.254.1.1").forEach { ip ->
            exceedLimit(ip)
            assertEquals(429, send(ip).status)
            assertEquals(emptyList(), actionsOf("IP", ip))
        }
    }

    @Test
    fun `프록시가 사용자 IP를 알려 주지 않으면 프록시 IP를 하루 차단하지 않는다`() {
        val proxyIp = "198.51.100.11"
        repeat(8) {
            mockMvc.get(PATH) {
                header(TrustedProxyFilter.SECRET_HEADER, "test-proxy-secret-at-least-32-bytes-long")
                with { it.apply { remoteAddr = proxyIp } }
            }
        }
        assertEquals(emptyList(), actionsOf("IP", proxyIp))
    }

    @Test
    fun `프록시를 거친 공격은 프록시가 아니라 사용자 IP를 막는다`() {
        val proxyIp = "198.51.100.12"
        val clientIp = "198.51.100.13"
        repeat(6) {
            mockMvc.get(PATH) {
                header(TrustedProxyFilter.SECRET_HEADER, "test-proxy-secret-at-least-32-bytes-long")
                header(TrustedProxyFilter.CLIENT_IP_HEADER, clientIp)
                with { it.apply { remoteAddr = proxyIp } }
            }
        }
        assertEquals(listOf("BLOCK"), actionsOf("IP", clientIp))
        assertEquals(emptyList(), actionsOf("IP", proxyIp))
    }

    @Test
    fun `표에 잘못된 종류나 동작을 넣을 수 없다`() {
        assertFailsWith<DataIntegrityViolationException> { insert("ALL", "198.51.100.14") }
        assertFailsWith<DataIntegrityViolationException> { insert("IP", "198.51.100.14", action = "DROP") }
    }

    @Test
    fun `끝난 지 30일이 지난 줄만 지운다`() {
        insert("IP", "198.51.100.15")
        insert("IP", "198.51.100.16")
        insert("IP", "198.51.100.17")
        jdbcTemplate.update("update request_blocks set expires_at = now() - interval '31 days' where target = '198.51.100.15'")
        jdbcTemplate.update("update request_blocks set expires_at = null where target = '198.51.100.16'")
        requestBlockService.deleteExpiredBlocks()
        assertEquals(emptyList(), actionsOf("IP", "198.51.100.15"))
        assertEquals(listOf("BLOCK"), actionsOf("IP", "198.51.100.16"))
        assertEquals(listOf("BLOCK"), actionsOf("IP", "198.51.100.17"))
    }

    // 한도 2번과 차단 기준 3번을 채웁니다.
    private fun exceedLimit(ip: String) = repeat(5) { send(ip) }

    private fun send(ip: String, path: String = PATH, token: String? = null): MockHttpServletResponse =
        mockMvc.get(path) {
            with { it.apply { remoteAddr = ip } }
            if (token != null) header(HttpHeaders.AUTHORIZATION, "Bearer $token")
        }.andReturn().response

    private fun retryAfter(response: MockHttpServletResponse): Long =
        response.getHeader(HttpHeaders.RETRY_AFTER)?.toLong() ?: 0

    private fun insert(type: String, target: String, action: String = "BLOCK") {
        jdbcTemplate.update(
            "insert into request_blocks (target_type, target, action) values (?, ?, ?)",
            type,
            target,
            action
        )
    }

    private fun actionsOf(type: String, target: String): List<String?> = jdbcTemplate.queryForList(
        "select action from request_blocks where target_type = ? and target = ?",
        String::class.java,
        type,
        target
    )

    companion object {
        private const val PATH = "/api/v1/posts"
        private const val SECONDS_PER_DAY = 86_400L
    }
}
