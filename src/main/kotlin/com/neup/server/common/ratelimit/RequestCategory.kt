package com.neup.server.common.ratelimit

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpMethod

enum class RequestCategory {
    AUTH,
    WRITE,
    READ;

    companion object {
        private val AUTH_PATH_PREFIXES = listOf("/oauth2/", "/login/", "/api/v1/auth/")
        private val READ_METHODS = setOf(HttpMethod.GET.name(), HttpMethod.HEAD.name(), HttpMethod.OPTIONS.name())

        fun of(request: HttpServletRequest): RequestCategory {
            val path = request.requestURI
            if (AUTH_PATH_PREFIXES.any { path.startsWith(it) }) return AUTH
            return if (request.method in READ_METHODS) READ else WRITE
        }
    }
}
