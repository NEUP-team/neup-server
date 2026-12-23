package com.neup.server.common.ratelimit

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.filter.OncePerRequestFilter

// IP를 바꿔 가며 보내는 계정도 막기 위해, 서명을 확인한 토큰의 사용자로 한 번 더 셉니다.
class AccountRateLimitFilter(private val rateLimitGuard: RateLimitGuard) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val authentication = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        val userId = authentication?.token?.subject
        if (userId == null) {
            filterChain.doFilter(request, response)
            return
        }
        val target = BlockTarget(BlockTargetType.USER, userId)
        if (rateLimitGuard.isAllowed(request, response, target, isBlockable = true)) {
            filterChain.doFilter(request, response)
        }
    }
}
