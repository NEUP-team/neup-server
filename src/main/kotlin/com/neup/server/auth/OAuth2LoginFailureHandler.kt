package com.neup.server.auth

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.security.core.AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.web.authentication.AuthenticationFailureHandler
import org.springframework.stereotype.Component

@Component
class OAuth2LoginFailureHandler(private val properties: AuthProperties) : AuthenticationFailureHandler {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun onAuthenticationFailure(
        request: HttpServletRequest,
        response: HttpServletResponse,
        exception: AuthenticationException
    ) {
        // 제공자 응답이나 토큰 값은 남기지 않고 오류 종류만 남깁니다.
        val errorCode = (exception as? OAuth2AuthenticationException)?.error?.errorCode ?: exception.javaClass.simpleName
        log.warn("소셜 로그인 실패: {}", errorCode)
        response.sendRedirect("${properties.frontUrl}${OAuth2LoginSuccessHandler.CALLBACK_PATH}?error=LOGIN_FAILED")
    }
}
