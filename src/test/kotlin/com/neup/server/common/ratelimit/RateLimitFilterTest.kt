package com.neup.server.common.ratelimit

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.net.URI

@SpringBootTest(
    properties = [
        "neup.rate-limit.auth-per-minute=2",
        "neup.rate-limit.write-per-minute=3",
        "neup.rate-limit.read-per-minute=4",
        "neup.rate-limit.search-per-minute=2"
    ]
)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class RateLimitFilterTest(@Autowired private val mockMvc: MockMvc) {

    @Test
    fun `읽기 요청이 한도를 넘으면 429와 Retry-After로 응답한다`() {
        val ip = "203.0.113.1"
        repeat(4) {
            mockMvc.get("/api/v1/unknown") { with { it.apply { remoteAddr = ip } } }
                .andExpect { status { isNotFound() } }
        }
        mockMvc.get("/api/v1/unknown") { with { it.apply { remoteAddr = ip } } }.andExpect {
            status { isTooManyRequests() }
            header { exists(HttpHeaders.RETRY_AFTER) }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
        }
    }

    @Test
    fun `쓰기 요청은 읽기보다 낮은 한도로 막는다`() {
        val ip = "203.0.113.2"
        repeat(3) {
            mockMvc.post("/api/v1/unknown") { with { it.apply { remoteAddr = ip } } }
        }
        mockMvc.post("/api/v1/unknown") { with { it.apply { remoteAddr = ip } } }.andExpect {
            status { isTooManyRequests() }
        }
        mockMvc.get("/api/v1/unknown") { with { it.apply { remoteAddr = ip } } }.andExpect {
            status { isNotFound() }
        }
    }

    @Test
    fun `검색은 주소와 상관없이 읽기와 따로 더 낮은 한도로 막는다`() {
        val ip = "203.0.113.6"
        listOf("/api/v1/posts?keyword=a", "/api/v1/posts/?%6Beyword=b").forEach { path ->
            mockMvc.get(URI.create(path)) { with { it.apply { remoteAddr = ip } } }
        }
        mockMvc.get("/api/v1/posts?keyword=c") { with { it.apply { remoteAddr = ip } } }.andExpect {
            status { isTooManyRequests() }
            header { exists(HttpHeaders.RETRY_AFTER) }
        }
        mockMvc.get("/api/v1/posts") { with { it.apply { remoteAddr = ip } } }.andExpect {
            status { isOk() }
        }
    }

    @Test
    fun `로그인 주소는 가장 낮은 한도로 막는다`() {
        val ip = "203.0.113.3"
        repeat(2) {
            mockMvc.post("/api/v1/auth/unknown") { with { it.apply { remoteAddr = ip } } }
        }
        mockMvc.post("/api/v1/auth/unknown") { with { it.apply { remoteAddr = ip } } }.andExpect {
            status { isTooManyRequests() }
        }
    }

    @Test
    fun `IP가 다르면 한도를 따로 센다`() {
        repeat(2) {
            mockMvc.post("/api/v1/auth/unknown") { with { it.apply { remoteAddr = "203.0.113.4" } } }
        }
        mockMvc.post("/api/v1/auth/unknown") { with { it.apply { remoteAddr = "203.0.113.5" } } }.andExpect {
            status { isNotFound() }
        }
    }
}
