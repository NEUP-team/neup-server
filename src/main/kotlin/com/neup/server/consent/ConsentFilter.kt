package com.neup.server.consent

import com.neup.server.common.ErrorResponseWriter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpMethod
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.web.filter.OncePerRequestFilter

// 화면을 거치지 않고 보낸 요청도 막습니다. 새 API를 만들며 확인을 빠뜨리지 않게, 열어 둘 것만 적고 나머지는 모두 막습니다.
class ConsentFilter(
    private val consentService: ConsentService,
    private val errorResponseWriter: ErrorResponseWriter
) : OncePerRequestFilter() {

    // 주소를 다르게 적어(%6De 등) 피하지 못하게, 문자열이 아니라 로그인 확인과 같은 방식으로 주소를 비교합니다.
    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        if (OPEN_REQUESTS.any { it.matches(request) }) return true
        return request.method in READ_METHODS && MY_REQUESTS.none { it.matches(request) }
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val authentication = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        val userId = authentication?.token?.subject?.toLongOrNull()
        val rejection = userId?.let { consentService.findRejection(it) }
        if (rejection != null) {
            errorResponseWriter.write(response, rejection)
            return
        }
        filterChain.doFilter(request, response)
    }

    companion object {
        private val paths = PathPatternRequestMatcher.withDefaults()
        private val READ_METHODS = setOf(HttpMethod.GET.name(), HttpMethod.HEAD.name())
        private val MY_REQUESTS = listOf(paths.matcher("/api/v1/users/me"), paths.matcher("/api/v1/users/me/**"))

        // 로그인 상태를 확인하고, 동의하거나, 동의하지 않고 떠나는 데 필요한 것입니다.
        private val OPEN_REQUESTS = listOf(
            paths.matcher("/api/v1/auth/**"),
            paths.matcher(HttpMethod.GET, "/api/v1/users/me"),
            paths.matcher(HttpMethod.DELETE, "/api/v1/users/me"),
            paths.matcher("/api/v1/users/me/consent"),
            paths.matcher(HttpMethod.PUT, "/api/v1/users/me/consent/analytics")
        )
    }
}
