package com.neup.server.user

import com.neup.server.auth.RefreshTokenCookie
import com.neup.server.auth.userId
import com.neup.server.moderation.ContentChecker
import com.neup.server.sanction.SanctionService
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/users")
class UserController(
    private val userService: UserService,
    private val withdrawalService: WithdrawalService,
    private val contentChecker: ContentChecker,
    private val sanctionService: SanctionService,
    private val refreshTokenCookie: RefreshTokenCookie
) {

    @GetMapping("/me")
    fun getMe(@AuthenticationPrincipal jwt: Jwt): UserResponse = userService.getMe(jwt.userId())

    @GetMapping("/me/stats")
    fun getMyStats(@AuthenticationPrincipal jwt: Jwt): UserStatsResponse = userService.getStats(jwt.userId())

    @GetMapping("/{userId}")
    fun getProfile(@PathVariable userId: Long): UserProfileResponse = userService.getProfile(userId)

    @PatchMapping("/me")
    fun updateMe(
        @AuthenticationPrincipal jwt: Jwt,
        @Valid @RequestBody request: UpdateNicknameRequest
    ): UserResponse {
        // 닉네임은 이미 올린 글에도 보이므로, 쓰기 정지 중에 하고 싶은 말을 닉네임에 적지 못하게 합니다.
        sanctionService.checkCanWrite(jwt.userId())
        contentChecker.checkNickname(jwt.userId(), request.nickname)
        return userService.changeNickname(jwt.userId(), request.nickname)
    }

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun withdraw(@AuthenticationPrincipal jwt: Jwt, response: HttpServletResponse) {
        withdrawalService.withdraw(jwt.userId())
        refreshTokenCookie.clear(response)
    }
}
