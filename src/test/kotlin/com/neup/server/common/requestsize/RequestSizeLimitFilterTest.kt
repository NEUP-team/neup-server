package com.neup.server.common.requestsize

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post

@SpringBootTest(properties = ["neup.request.max-body-bytes=32"])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class RequestSizeLimitFilterTest(@Autowired private val mockMvc: MockMvc) {

    @Test
    fun `상한 안의 본문은 그대로 처리한다`() {
        mockMvc.post("/api/v1/test/errors/validation") {
            with(user("tester"))
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"늪"}"""
        }.andExpect {
            status { isOk() }
        }
    }

    @Test
    fun `길이가 상한을 넘는 본문은 413으로 막는다`() {
        mockMvc.post("/api/v1/test/errors/validation") {
            with(user("tester"))
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"${"a".repeat(64)}"}"""
        }.andExpect {
            status { isContentTooLarge() }
            jsonPath("$.code") { value("PAYLOAD_TOO_LARGE") }
        }
    }
}
