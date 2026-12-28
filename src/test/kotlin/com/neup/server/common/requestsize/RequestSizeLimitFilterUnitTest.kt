package com.neup.server.common.requestsize

import com.neup.server.common.ErrorResponseWriter
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RequestSizeLimitFilterUnitTest {

    private val filter = RequestSizeLimitFilter(RequestSizeProperties(maxBodyBytes = 8), ErrorResponseWriter(JsonMapper()))

    @Test
    fun `길이를 알리지 않은 본문도 상한을 넘게 읽으면 읽기를 멈춘다`() {
        val request = UnknownLengthRequest("123456789".toByteArray())
        val readAll = FilterChain { req, _ -> req.inputStream.readAllBytes() }
        assertFailsWith<IOException> { filter.doFilter(request, MockHttpServletResponse(), readAll) }
    }

    @Test
    fun `길이를 알리지 않은 본문이 상한 안이면 끝까지 읽는다`() {
        val request = UnknownLengthRequest("12345678".toByteArray())
        val readBytes = mutableListOf<Int>()
        val readAll = FilterChain { req, _ -> readBytes.add(req.inputStream.readAllBytes().size) }
        filter.doFilter(request, MockHttpServletResponse(), readAll)
        assertEquals(listOf(8), readBytes)
    }

    @Test
    fun `길이를 알리지 않은 본문을 한 바이트씩 읽어도 상한을 넘으면 멈춘다`() {
        val request = UnknownLengthRequest("123456789".toByteArray())
        var readCount = 0
        val readOneByOne = FilterChain { req, _ -> while (req.inputStream.read() != -1) readCount += 1 }
        assertFailsWith<IOException> { filter.doFilter(request, MockHttpServletResponse(), readOneByOne) }
        assertEquals(8, readCount)
    }

    @Test
    fun `알린 길이가 상한과 같으면 받고 한 바이트라도 넘으면 413이다`() {
        assertEquals(200, statusOf(bodyLength = 8))
        assertEquals(413, statusOf(bodyLength = 9))
    }

    private fun statusOf(bodyLength: Int): Int {
        val request = MockHttpServletRequest("POST", "/api/v1/test")
        request.setContent(ByteArray(bodyLength))
        val response = MockHttpServletResponse()
        filter.doFilter(request, response) { _, _ -> }
        return response.status
    }

    private class UnknownLengthRequest(body: ByteArray) : MockHttpServletRequest("POST", "/api/v1/test") {
        init {
            setContent(body)
        }

        override fun getContentLengthLong(): Long = -1
    }
}
