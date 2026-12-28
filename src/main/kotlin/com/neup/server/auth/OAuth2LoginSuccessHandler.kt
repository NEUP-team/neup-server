package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken
import org.springframework.security.web.authentication.AuthenticationSuccessHandler
import org.springframework.stereotype.Component

@Component
class OAuth2LoginSuccessHandler(
    private val userService: UserService,
    private val authService: AuthService,
    private val refreshTokenCookie: RefreshTokenCookie,
    private val properties: AuthProperties
) : AuthenticationSuccessHandler {

    override fun onAuthenticationSuccess(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication
    ) {
        val token = authentication as OAuth2AuthenticationToken
        val provider = AuthProvider.fromRegistrationId(token.authorizedClientRegistrationId)
        val user = try {
            userService.findOrCreate(provider, token.name)
        } catch (e: ApiException) {
            if (e.errorCode != ErrorCode.ACCOUNT_SUSPENDED) throw e
            response.sendRedirect("${properties.frontUrl}$CALLBACK_PATH?error=${e.errorCode}")
            return
        }
        refreshTokenCookie.add(response, authService.issueRefreshToken(user.id))
        val query = if (user.isRestored) RESTORED_QUERY else ""
        response.sendRedirect("${properties.frontUrl}$CALLBACK_PATH$query")
    }

    companion object {
        const val CALLBACK_PATH = "/login/callback"
        private const val RESTORED_QUERY = "?restored=true"
    }
}
