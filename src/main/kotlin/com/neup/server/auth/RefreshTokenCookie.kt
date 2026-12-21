package com.neup.server.auth

import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class RefreshTokenCookie(private val properties: AuthProperties) {

    fun add(response: HttpServletResponse, token: String) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(token, properties.refreshTokenValidity).toString())
    }

    fun clear(response: HttpServletResponse) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
    }

    private fun cookie(value: String, maxAge: Duration): ResponseCookie =
        ResponseCookie.from(NAME, value)
            .httpOnly(true)
            .secure(properties.cookieSecure)
            .sameSite("Lax")
            .path(PATH)
            .maxAge(maxAge)
            .build()

    companion object {
        const val NAME = "refresh_token"
        const val PATH = "/api/v1/auth"
    }
}
