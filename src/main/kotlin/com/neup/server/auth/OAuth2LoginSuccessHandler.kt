package com.neup.server.auth

import com.neup.server.sanction.AccountSuspendedException
import com.neup.server.user.AuthProvider
import com.neup.server.user.SocialAccount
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
    private val signupTicketProvider: SignupTicketProvider,
    private val signupTicketCookie: SignupTicketCookie,
    private val properties: AuthProperties
) : AuthenticationSuccessHandler {

    override fun onAuthenticationSuccess(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication
    ) {
        val token = authentication as OAuth2AuthenticationToken
        val account = SocialAccount(AuthProvider.fromRegistrationId(token.authorizedClientRegistrationId), token.name)
        val user = try {
            userService.findForLogin(account)
        } catch (e: AccountSuspendedException) {
            // 이용이 정지되면 토큰이 없어 API로 물을 수 없으므로, 어긴 규칙을 주소에 담아 알립니다.
            val ruleQuery = e.violatedRule?.let { "&violatedRule=$it" }.orEmpty()
            response.sendRedirect("${properties.frontUrl}$CALLBACK_PATH?error=${e.errorCode}$ruleQuery")
            return
        }
        if (user == null) {
            // 전에 다른 계정으로 로그인한 쿠키가 남아 있으면, 동의하지 않고 나간 뒤 그 계정으로 로그인된 채 보이게 됩니다.
            refreshTokenCookie.clear(response)
            signupTicketCookie.add(response, signupTicketProvider.issue(account))
            response.sendRedirect("${properties.frontUrl}$CALLBACK_PATH$SIGNUP_REQUIRED_QUERY")
            return
        }
        signupTicketCookie.clear(response)
        refreshTokenCookie.add(response, authService.issueRefreshToken(user.id))
        val query = if (user.isRestored) RESTORED_QUERY else ""
        response.sendRedirect("${properties.frontUrl}$CALLBACK_PATH$query")
    }

    companion object {
        const val CALLBACK_PATH = "/login/callback"
        private const val RESTORED_QUERY = "?restored=true"
        private const val SIGNUP_REQUIRED_QUERY = "?signupRequired=true"
    }
}
