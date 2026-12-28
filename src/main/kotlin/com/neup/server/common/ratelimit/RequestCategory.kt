package com.neup.server.common.ratelimit

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpMethod
import java.net.URLDecoder

enum class RequestCategory {
    AUTH,
    WRITE,
    READ,
    SEARCH;

    companion object {
        private const val SEARCH_PARAMETER = "keyword"
        private val AUTH_PATH_PREFIXES = listOf("/oauth2/", "/login/", "/api/v1/auth/")
        private val READ_METHODS = setOf(HttpMethod.GET.name(), HttpMethod.HEAD.name(), HttpMethod.OPTIONS.name())

        fun of(request: HttpServletRequest): RequestCategory {
            val path = request.requestURI
            if (AUTH_PATH_PREFIXES.any { path.startsWith(it) }) return AUTH
            if (request.method !in READ_METHODS) return WRITE
            // 주소를 다르게 적어 검색 한도를 피하지 못하게 경로는 보지 않습니다.
            return if (hasSearchParameter(request)) SEARCH else READ
        }

        // getParameter는 쿼리가 잘못되면 예외가 나서 세지 못하고 지나가게 되므로 쿼리 문자열을 직접 봅니다.
        private fun hasSearchParameter(request: HttpServletRequest): Boolean =
            request.queryString.orEmpty().split('&').any { decode(it.substringBefore('=')) == SEARCH_PARAMETER }

        private fun decode(name: String): String? = try {
            URLDecoder.decode(name, Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
