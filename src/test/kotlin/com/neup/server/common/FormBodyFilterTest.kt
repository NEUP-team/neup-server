package com.neup.server.common

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import java.net.Socket
import kotlin.test.assertContains

// MockMvc는 본문을 실제 서버처럼 풀지 않아 문제가 드러나지 않으므로, 서버를 띄우고 그대로 보냅니다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration::class)
class FormBodyFilterTest(@LocalServerPort private val port: Int) {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "POST /oauth2/authorization/google",
            "PUT /oauth2/authorization/google",
            "PUT /login/oauth2/code/google",
            "PUT /api/v1/auth/refresh",
            "PUT /api/v1/posts"
        ]
    )
    fun `폼 본문이 깨진 요청은 415 UNSUPPORTED_MEDIA_TYPE으로 응답한다`(target: String) {
        listOf("application/x-www-form-urlencoded", " Application/X-WWW-Form-Urlencoded ; charset=UTF-8").forEach { contentType ->
            assertRejected(send(target, contentType, "x=%zz"))
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "POST /oauth2/authorization/google",
            "GET /oauth2/authorization/google",
            "POST /api/v1/auth/refresh",
            "POST /api/v1/auth/logout",
            "GET /api/v1/posts"
        ]
    )
    fun `여러 부분으로 나눈 본문은 415 UNSUPPORTED_MEDIA_TYPE으로 응답한다`(target: String) {
        listOf("multipart/form-data", "Multipart/Mixed").forEach { contentType ->
            assertRejected(send(target, contentType, "x=1"))
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["GET /oauth2/authorization/google", "POST /oauth2/authorization/google"])
    fun `폼이 아니면 로그인 시작 주소는 그대로 로그인 화면으로 보낸다`(target: String) {
        assertContains(send(target, null, ""), "HTTP/1.1 302")
        assertContains(send(target, "application/json", "{}"), "HTTP/1.1 302")
    }

    private fun assertRejected(response: String) {
        assertContains(response, "HTTP/1.1 415")
        assertContains(response, "\"UNSUPPORTED_MEDIA_TYPE\"")
    }

    private fun send(target: String, contentType: String?, body: String): String =
        Socket("127.0.0.1", port).use { socket ->
            val contentTypeHeader = if (contentType == null) "" else "Content-Type: $contentType\r\n"
            val headers = "Host: localhost\r\nConnection: close\r\n${contentTypeHeader}Content-Length: ${body.length}\r\n"
            socket.soTimeout = 10_000
            socket.getOutputStream().write("$target HTTP/1.1\r\n$headers\r\n$body".toByteArray())
            socket.getInputStream().readBytes().decodeToString()
        }
}
