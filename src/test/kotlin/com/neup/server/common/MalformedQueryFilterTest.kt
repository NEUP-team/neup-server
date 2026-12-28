package com.neup.server.common

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import java.net.Socket
import kotlin.test.assertContains

// MockMvc는 주소를 실제 서버처럼 풀지 않아 문제가 드러나지 않으므로, 서버를 띄우고 깨진 주소를 그대로 보냅니다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration::class)
class MalformedQueryFilterTest(@LocalServerPort private val port: Int) {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "/api/v1/posts?x=%zz",
            "/api/v1/posts?x=%2z",
            "/api/v1/posts?x=%z2",
            "/api/v1/posts?x=%2",
            "/api/v1/posts?x=%",
            "/api/v1/posts?x=%FF",
            "/api/v1/posts?x=%EB%8A",
            "/api/v1/posts?%zz=1",
            "/api/v1/unknown?x=%zz",
            "/oauth2/authorization/google?x=%zz",
            "/login/oauth2/code/google?code=%zz&state=a"
        ]
    )
    fun `주소의 물음표 뒤가 깨진 요청은 400 INVALID_REQUEST로 응답한다`(target: String) {
        val response = send(target)

        assertContains(response, "HTTP/1.1 400")
        assertContains(response, "\"INVALID_REQUEST\"")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "/api/v1/posts",
            "/api/v1/posts?",
            "/api/v1/posts?x=1",
            "/api/v1/posts?x=%41%ea%b0%80b",
            "/api/v1/posts?x=%0A",
            "/api/v1/posts?keyword=%EB%8A%AA+100%25&size=5"
        ]
    )
    fun `바르게 적은 주소는 그대로 처리한다`(target: String) {
        assertContains(send(target), "HTTP/1.1 200")
    }

    private fun send(target: String): String =
        Socket("127.0.0.1", port).use { socket ->
            val request = "GET $target HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
            socket.soTimeout = 10_000
            socket.getOutputStream().write(request.toByteArray())
            socket.getInputStream().readBytes().decodeToString()
        }
}
