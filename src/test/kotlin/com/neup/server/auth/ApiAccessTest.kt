package com.neup.server.auth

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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ApiAccessTest(@Autowired private val mockMvc: MockMvc) {

    @Test
    fun `읽기 요청은 로그인 없이 받는다`() {
        mockMvc.get("/api/v1/unknown").andExpect {
            status { isNotFound() }
        }
    }

    @Test
    fun `쓰기 요청은 로그인 없이 보내면 401 UNAUTHORIZED로 응답한다`() {
        mockMvc.post("/api/v1/posts").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `내 정보는 로그인 없이 볼 수 없다`() {
        mockMvc.get("/api/v1/users/me").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `정해 두지 않은 주소는 막는다`() {
        mockMvc.get("/actuator/env").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `화면 주소에서 온 요청은 쿠키를 실은 CORS를 허용한다`() {
        mockMvc.options("/api/v1/auth/refresh") {
            header(HttpHeaders.ORIGIN, "http://localhost:8080")
            header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
        }.andExpect {
            status { isOk() }
            header { string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:8080") }
            header { string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true") }
        }
    }

    @Test
    fun `다른 주소에서 온 CORS 요청은 막는다`() {
        mockMvc.options("/api/v1/auth/refresh") {
            header(HttpHeaders.ORIGIN, "https://evil.example")
            header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
        }.andExpect {
            status { isForbidden() }
            header { doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN) }
        }
    }
}
