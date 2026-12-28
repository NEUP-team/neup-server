package com.neup.server.sanction

import com.neup.server.common.ErrorCode
import com.neup.server.common.ErrorResponseWriter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpMethod
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.filter.OncePerRequestFilter

// 이용 정지 전에 받은 액세스 토큰이 남아 있어도 아무것도 바꾸지 못하게 합니다. 새 API를 만들며 확인을 빠뜨리지 않게 한곳에서 막습니다.
// 읽기까지 확인하면 요청마다 DB를 읽게 되므로, 읽기는 토큰이 만료될 때까지 둡니다.
class BannedUserFilter(
    private val sanctionService: SanctionService,
    private val errorResponseWriter: ErrorResponseWriter
) : OncePerRequestFilter() {

    // 재발급은 AuthService가 따로 막고, 로그아웃은 이용이 정지돼도 할 수 있어야 합니다.
    override fun shouldNotFilter(request: HttpServletRequest): Boolean =
        request.method in READ_METHODS || request.requestURI.startsWith(AUTH_PATH_PREFIX)

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val authentication = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        val userId = authentication?.token?.subject?.toLongOrNull()
        if (userId != null && sanctionService.isBanned(userId)) {
            errorResponseWriter.write(response, ErrorCode.ACCOUNT_SUSPENDED)
            return
        }
        filterChain.doFilter(request, response)
    }

    companion object {
        private const val AUTH_PATH_PREFIX = "/api/v1/auth/"
        private val READ_METHODS = setOf(HttpMethod.GET.name(), HttpMethod.HEAD.name(), HttpMethod.OPTIONS.name())
    }
}
