package com.neup.server.common

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

// 깨진 폼 본문을 라이브러리(로그인 필터 등)가 읽다 실패하면 서버 오류로 답하고 오류 알림까지 울립니다. 폼을 받는 API가 없으므로 읽기 전에 모두 거절합니다.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 4)
class FormBodyFilter(private val errorResponseWriter: ErrorResponseWriter) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val contentType = request.contentType.orEmpty().trim()
        if (FORM_TYPE_PREFIXES.any { contentType.startsWith(it, ignoreCase = true) }) {
            errorResponseWriter.write(response, ErrorCode.UNSUPPORTED_MEDIA_TYPE)
        } else {
            filterChain.doFilter(request, response)
        }
    }

    companion object {
        private val FORM_TYPE_PREFIXES = listOf("application/x-www-form-urlencoded", "multipart/")
    }
}
