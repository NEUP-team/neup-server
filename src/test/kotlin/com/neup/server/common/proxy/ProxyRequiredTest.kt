package com.neup.server.common.proxy

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.options
import org.springframework.test.web.servlet.post

@SpringBootTest(
    properties = [
        "neup.proxy.secret=test-proxy-secret-at-least-32-bytes-long",
        "neup.proxy.required=true"
    ]
)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ProxyRequiredTest(@Autowired private val mockMvc: MockMvc) {

    @Test
    fun `프록시를 거친 요청은 받는다`() {
        mockMvc.get("/api/v1/posts") {
            header(TrustedProxyFilter.SECRET_HEADER, SECRET)
            header(TrustedProxyFilter.CLIENT_IP_HEADER, "198.51.100.1")
        }.andExpect { status { isOk() } }
    }

    @Test
    fun `서버로 직접 온 요청은 로그인이 필요 없는 주소도 막는다`() {
        mockMvc.get("/api/v1/posts").andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("FORBIDDEN") }
        }
    }

    @Test
    fun `비밀 값이 틀린 요청은 막는다`() {
        mockMvc.get("/api/v1/posts") {
            header(TrustedProxyFilter.SECRET_HEADER, "wrong-proxy-secret-at-least-32-bytes-long")
        }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `서버로 직접 온 로그인 시작과 재발급도 막는다`() {
        mockMvc.get("/oauth2/authorization/google").andExpect {
            status { isForbidden() }
            header { doesNotExist(HttpHeaders.SET_COOKIE) }
        }
        mockMvc.post("/api/v1/auth/refresh").andExpect { status { isForbidden() } }
    }

    @Test
    fun `서버로 직접 온 사전 요청에는 허용 출처를 알려 주지 않는다`() {
        mockMvc.options("/api/v1/posts") {
            header(HttpHeaders.ORIGIN, "http://localhost:8080")
            header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
        }.andExpect {
            status { isForbidden() }
            header { doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN) }
        }
    }

    companion object {
        private const val SECRET = "test-proxy-secret-at-least-32-bytes-long"
    }
}
