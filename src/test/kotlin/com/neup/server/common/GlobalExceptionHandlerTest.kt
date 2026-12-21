package com.neup.server.common

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GlobalExceptionHandlerTest(@Autowired private val mockMvc: MockMvc) {

    @Test
    fun `ApiException은 지정한 상태와 코드로 응답한다`() {
        mockMvc.get("/api/v1/test/errors/api").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NOT_FOUND") }
            jsonPath("$.message") { value(ErrorCode.NOT_FOUND.message) }
        }
    }

    @Test
    fun `검증에 실패한 요청은 INVALID_REQUEST로 응답한다`() {
        mockMvc.post("/api/v1/test/errors/validation") {
            with(user("tester"))
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"열한글자가넘는이름입니다"}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `읽을 수 없는 본문은 INVALID_REQUEST로 응답한다`() {
        mockMvc.post("/api/v1/test/errors/validation") {
            with(user("tester"))
            contentType = MediaType.APPLICATION_JSON
            content = "{"
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `없는 주소는 NOT_FOUND로 응답한다`() {
        mockMvc.get("/api/v1/unknown").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NOT_FOUND") }
        }
    }

    @Test
    fun `지원하지 않는 요청 방식은 METHOD_NOT_ALLOWED로 응답한다`() {
        mockMvc.post("/api/v1/test/errors/api") { with(user("tester")) }.andExpect {
            status { isMethodNotAllowed() }
            jsonPath("$.code") { value("METHOD_NOT_ALLOWED") }
        }
    }

    @Test
    fun `처리하지 못한 예외는 INTERNAL_SERVER_ERROR로 응답한다`() {
        mockMvc.get("/api/v1/test/errors/unexpected").andExpect {
            status { isInternalServerError() }
            jsonPath("$.code") { value("INTERNAL_SERVER_ERROR") }
        }
    }
}
