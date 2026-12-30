package com.neup.server.auth

import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class SignupTicketCookie(private val properties: AuthProperties) {

    // 기간을 정하지 않아 브라우저를 닫으면 사라집니다. 열어 두어도 SignupTicketProvider가 정한 시간이 지나면 쓸 수 없습니다.
    fun add(response: HttpServletResponse, ticket: String) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(ticket).build().toString())
    }

    fun clear(response: HttpServletResponse) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("").maxAge(Duration.ZERO).build().toString())
    }

    private fun cookie(value: String): ResponseCookie.ResponseCookieBuilder =
        ResponseCookie.from(NAME, value)
            .httpOnly(true)
            .secure(properties.cookieSecure)
            .sameSite("Lax")
            .path(RefreshTokenCookie.PATH)

    companion object {
        const val NAME = "signup_ticket"
    }
}
