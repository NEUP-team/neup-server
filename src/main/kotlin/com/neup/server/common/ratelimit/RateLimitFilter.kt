package com.neup.server.common.ratelimit

import com.neup.server.common.ErrorCode
import com.neup.server.common.ErrorResponseWriter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.web.filter.OncePerRequestFilter

class RateLimitFilter(
    private val rateLimiter: RateLimiter,
    private val properties: RateLimitProperties,
    private val errorResponseWriter: ErrorResponseWriter
) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val category = RequestCategory.of(request)
        val key = "${category.name}:${ClientKey.of(request.remoteAddr)}"
        if (rateLimiter.tryAcquire(key, limitOf(category))) {
            filterChain.doFilter(request, response)
            return
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, rateLimiter.secondsUntilNextWindow().toString())
        errorResponseWriter.write(response, ErrorCode.TOO_MANY_REQUESTS)
    }

    private fun limitOf(category: RequestCategory): Int = when (category) {
        RequestCategory.AUTH -> properties.authPerMinute
        RequestCategory.WRITE -> properties.writePerMinute
        RequestCategory.READ -> properties.readPerMinute
    }

    private enum class RequestCategory {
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
}
