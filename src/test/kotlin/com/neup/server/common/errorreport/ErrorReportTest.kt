package com.neup.server.common.errorreport

import com.neup.server.TestcontainersConfiguration
import com.sun.net.httpserver.HttpServer
import io.sentry.Sentry
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPInputStream
import kotlin.system.measureTimeMillis
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, ErrorReportTestController::class)
@DirtiesContext
class ErrorReportTest(@Autowired private val mockMvc: MockMvc) {

    @BeforeEach
    fun setUp() {
        Sentry.flush(FLUSH_TIMEOUT_MILLIS)
        received.clear()
        responseStatus = 200
        responseDelayMillis = 0
    }

    @Test
    fun `처리하지 못한 예외는 종류와 위치, 경로 모양, 환경, 버전을 보낸다`() {
        mockMvc.get("/api/v1/test/error-report/leak/1").andExpect { status { isInternalServerError() } }

        val report = receivedReports().single()
        assertContains(report, "IllegalStateException")
        assertContains(report, "IllegalArgumentException")
        assertContains(report, "ErrorReportTestController")
        assertContains(report, "GET /api/v1/test/error-report/leak/{id}")
        assertContains(report, "\"environment\":\"test-env\"")
        assertContains(report, "\"release\":\"test-release\"")
    }

    @Test
    fun `예외 메시지와 요청 정보는 보내지 않는다`() {
        mockMvc.get("/api/v1/test/error-report/leak-request/$SECRET?q=$SECRET") {
            header(HttpHeaders.USER_AGENT, SECRET)
            header("X-Forwarded-For", CLIENT_IP)
            header(HttpHeaders.COOKIE, "refresh_token=$SECRET")
            with { it.apply { remoteAddr = CLIENT_IP } }
        }.andExpect { status { isInternalServerError() } }

        val report = receivedReports().single()
        assertFalse(report.contains(SECRET), report)
        assertFalse(report.contains(CLIENT_IP), report)
        assertContains(report, "\"user\":{}")
        listOf("\"request\"", "\"breadcrumbs\"", "\"server_name\"").forEach {
            assertFalse(report.contains(it), report)
        }
    }

    @Test
    fun `로그에 넣은 값은 빼고 문구만 보낸다`() {
        LoggerFactory.getLogger("com.neup.server.test").error("차단하지 못했습니다. target={}", SECRET)

        val report = receivedReports().single()
        assertContains(report, "차단하지 못했습니다. target={}")
        assertFalse(report.contains(SECRET), report)
    }

    @Test
    fun `라이브러리의 오류 로그는 문구를 빼고 예외가 있을 때만 보낸다`() {
        val log = LoggerFactory.getLogger("org.example.Library")
        log.error("duplicate key ($SECRET)")
        log.error("failed: $SECRET", IllegalStateException(SECRET))

        val report = receivedReports().single()
        assertContains(report, "org.example.Library")
        assertFalse(report.contains(SECRET), report)
    }

    @Test
    fun `정상으로 거절한 요청과 경고 로그는 보내지 않는다`() {
        mockMvc.get("/api/v1/test/errors/api").andExpect { status { isNotFound() } }
        LoggerFactory.getLogger("com.neup.server.test").warn("경고", IllegalStateException("경고"))

        assertEquals(emptyList(), receivedReports())
    }

    @Test
    fun `같은 오류가 반복되면 하루 한도까지만 보낸다`() {
        repeat(15) {
            mockMvc.get("/api/v1/test/error-report/repeated").andExpect { status { isInternalServerError() } }
        }

        assertEquals(10, receivedReports().size)
    }

    @Test
    fun `Sentry가 오류를 돌려줘도 API 응답은 그대로다`() {
        responseStatus = 500

        mockMvc.get("/api/v1/test/error-report/unavailable").andExpect {
            status { isInternalServerError() }
            jsonPath("$.code") { value("INTERNAL_SERVER_ERROR") }
        }
        assertEquals(1, receivedReports().size)
    }

    @Test
    fun `Sentry가 느려도 API는 기다리지 않는다`() {
        responseDelayMillis = 3000

        val elapsedMillis = measureTimeMillis {
            mockMvc.get("/api/v1/test/error-report/slow").andExpect { status { isInternalServerError() } }
        }
        assertTrue(elapsedMillis < 2000, "$elapsedMillis")
        assertEquals(1, receivedReports().size)
    }

    private fun receivedReports(): List<String> {
        Sentry.flush(FLUSH_TIMEOUT_MILLIS)
        return received.toList()
    }

    companion object {
        private const val SECRET = "sensitive-value"
        private const val CLIENT_IP = "203.0.113.7"
        private const val FLUSH_TIMEOUT_MILLIS = 5000L
        private val received = CopyOnWriteArrayList<String>()

        @Volatile
        private var responseStatus = 200

        @Volatile
        private var responseDelayMillis = 0L

        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                received += GZIPInputStream(exchange.requestBody).readBytes().decodeToString()
                Thread.sleep(responseDelayMillis)
                exchange.sendResponseHeaders(responseStatus, -1)
                exchange.close()
            }
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun errorReportProperties(registry: DynamicPropertyRegistry) {
            registry.add("neup.error-report.dsn") { "http://key@127.0.0.1:${server.address.port}/1" }
            registry.add("neup.error-report.environment") { "test-env" }
            registry.add("neup.error-report.release") { "test-release" }
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.stop(0)
        }
    }
}
