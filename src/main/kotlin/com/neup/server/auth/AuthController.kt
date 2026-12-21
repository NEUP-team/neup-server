package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.CookieValue
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val authService: AuthService,
    private val refreshTokenCookie: RefreshTokenCookie
) {

    @PostMapping("/refresh")
    fun refresh(
        @CookieValue(name = RefreshTokenCookie.NAME, required = false) refreshToken: String?,
        response: HttpServletResponse
    ): AccessTokenResponse {
        if (refreshToken.isNullOrEmpty()) throw ApiException(ErrorCode.INVALID_REFRESH_TOKEN)
        val result = try {
            authService.refresh(refreshToken)
        } catch (e: ApiException) {
            refreshTokenCookie.clear(response)
            throw e
        }
        refreshTokenCookie.add(response, result.refreshToken)
        return AccessTokenResponse.from(result.accessToken)
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun logout(
        @CookieValue(name = RefreshTokenCookie.NAME, required = false) refreshToken: String?,
        response: HttpServletResponse
    ) {
        if (!refreshToken.isNullOrEmpty()) authService.logout(refreshToken)
        refreshTokenCookie.clear(response)
    }
}
