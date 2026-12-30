package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.consent.ConsentRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.CookieValue
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/auth/signup")
class SignupController(
    private val signupService: SignupService,
    private val signupTicketCookie: SignupTicketCookie,
    private val refreshTokenCookie: RefreshTokenCookie
) {

    @GetMapping
    fun getPending(
        @CookieValue(name = SignupTicketCookie.NAME, required = false) ticket: String?
    ): SignupResponse = signupService.getPending(ticket.orEmpty())

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun signUp(
        @CookieValue(name = SignupTicketCookie.NAME, required = false) ticket: String?,
        @Valid @RequestBody request: ConsentRequest,
        response: HttpServletResponse
    ): AccessTokenResponse {
        val result = try {
            signupService.signUp(ticket.orEmpty(), request)
        } catch (e: ApiException) {
            // 약관 판이 바뀐 경우처럼 다시 보내면 되는 실패에서는 쿠키를 남깁니다.
            if (e.errorCode == ErrorCode.SIGNUP_EXPIRED) signupTicketCookie.clear(response)
            throw e
        }
        refreshTokenCookie.add(response, result.refreshToken)
        signupTicketCookie.clear(response)
        return AccessTokenResponse.from(result.accessToken)
    }
}
