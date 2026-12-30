package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.consent.ConsentProperties
import com.neup.server.consent.ConsentRequest
import com.neup.server.consent.ConsentService
import com.neup.server.user.SocialAccount
import com.neup.server.user.UserService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class SignupService(
    private val signupTicketProvider: SignupTicketProvider,
    private val userService: UserService,
    private val consentService: ConsentService,
    private val authService: AuthService,
    private val accessTokenProvider: AccessTokenProvider,
    private val consentProperties: ConsentProperties
) {

    fun getPending(ticket: String): SignupResponse {
        readTicket(ticket)
        return SignupResponse(consentProperties.termsVersion)
    }

    // 회원, 동의 기록, 로그인을 한 트랜잭션으로 묶어, 동의 기록 없는 회원이 남지 않게 합니다.
    @Transactional(timeout = TIMEOUT_SECONDS)
    fun signUp(ticket: String, request: ConsentRequest): RefreshResult {
        val account = readTicket(ticket)
        // 이미 가입한 계정이면 거절해, 같은 값을 다시 보내 로그인하거나 이용 정지와 탈퇴 확인을 건너뛰지 못하게 합니다.
        val userId = userService.create(account) ?: throw ApiException(ErrorCode.SIGNUP_EXPIRED)
        consentService.agree(userId, request)
        return RefreshResult(accessTokenProvider.issue(userId), authService.issueRefreshToken(userId))
    }

    private fun readTicket(ticket: String): SocialAccount =
        signupTicketProvider.read(ticket) ?: throw ApiException(ErrorCode.SIGNUP_EXPIRED)

    companion object {
        private const val TIMEOUT_SECONDS = 10
    }
}
