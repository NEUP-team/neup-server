package com.neup.server.common.ratelimit

import com.neup.server.common.ErrorCode
import com.neup.server.common.ErrorResponseWriter
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component

@Component
class RateLimitGuard(
    private val rateLimiter: RateLimiter,
    private val requestBlocker: RequestBlocker,
    private val properties: RateLimitProperties,
    private val errorResponseWriter: ErrorResponseWriter
) {

    fun isAllowed(
        request: HttpServletRequest,
        response: HttpServletResponse,
        target: BlockTarget,
        isBlockable: Boolean
    ): Boolean {
        val secondsUntilUnblocked = requestBlocker.secondsUntilUnblocked(target)
        if (secondsUntilUnblocked != null) {
            reject(response, secondsUntilUnblocked)
            return false
        }
        val category = RequestCategory.of(request)
        if (rateLimiter.tryAcquire("${target.type}:${target.value}:$category", limitOf(category))) return true
        if (isBlockable) requestBlocker.recordRejection(target)
        reject(response, rateLimiter.secondsUntilNextWindow())
        return false
    }

    private fun reject(response: HttpServletResponse, retryAfterSeconds: Long) {
        response.setHeader(HttpHeaders.RETRY_AFTER, retryAfterSeconds.toString())
        errorResponseWriter.write(response, ErrorCode.TOO_MANY_REQUESTS)
    }

    private fun limitOf(category: RequestCategory): Int = when (category) {
        RequestCategory.AUTH -> properties.authPerMinute
        RequestCategory.WRITE -> properties.writePerMinute
        RequestCategory.READ -> properties.readPerMinute
        RequestCategory.SEARCH -> properties.searchPerMinute
    }
}
