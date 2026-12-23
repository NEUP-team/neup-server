package com.neup.server.common.ratelimit

import com.neup.server.common.IpAddressParser
import com.neup.server.common.proxy.TrustedProxyFilter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.filter.OncePerRequestFilter

class RateLimitFilter(private val rateLimitGuard: RateLimitGuard) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val target = BlockTarget(BlockTargetType.IP, ClientKey.of(request.remoteAddr))
        if (rateLimitGuard.isAllowed(request, response, target, isBlockable(request))) {
            filterChain.doFilter(request, response)
        }
    }

    // 프록시나 내부 주소는 모든 사용자가 함께 쓰는 IP라, 막으면 서비스 전체가 멈춥니다.
    private fun isBlockable(request: HttpServletRequest): Boolean {
        if (request.getAttribute(TrustedProxyFilter.UNKNOWN_CLIENT_ATTRIBUTE) != null) return false
        val address = IpAddressParser.parse(request.remoteAddr) ?: return false
        return !(address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress)
    }
}
