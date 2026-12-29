package com.neup.server.common

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

// 깨진 쿼리를 라이브러리(로그인 필터 등)가 읽다 실패하면 서버 오류로 답하고 오류 알림까지 울리므로 먼저 거절합니다. 요청 제한 다음에 두어 이런 요청도 셉니다.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 3)
class MalformedQueryFilter(private val errorResponseWriter: ErrorResponseWriter) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        if (isDecodable(request.queryString.orEmpty())) {
            filterChain.doFilter(request, response)
        } else {
            errorResponseWriter.write(response, ErrorCode.INVALID_REQUEST)
        }
    }

    private fun isDecodable(query: String): Boolean {
        if ('%' !in query) return true
        val bytes = percentDecode(query) ?: return false
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }

    private fun percentDecode(query: String): ByteArray? {
        val segments = query.split('%')
        val bytes = ByteArrayOutputStream(query.length)
        bytes.writeBytes(segments.first().toByteArray())
        segments.drop(1).forEach { segment ->
            if (segment.length < HEX_LENGTH) return null
            val high = Character.digit(segment[0], HEX_RADIX)
            val low = Character.digit(segment[1], HEX_RADIX)
            if (high < 0 || low < 0) return null
            bytes.write(high * HEX_RADIX + low)
            bytes.writeBytes(segment.drop(HEX_LENGTH).toByteArray())
        }
        return bytes.toByteArray()
    }

    companion object {
        private const val HEX_LENGTH = 2
        private const val HEX_RADIX = 16
    }
}
