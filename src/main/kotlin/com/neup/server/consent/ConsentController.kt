package com.neup.server.consent

import com.neup.server.auth.userId
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/users/me/consent")
class ConsentController(private val consentService: ConsentService) {

    @GetMapping
    fun getMyConsent(@AuthenticationPrincipal jwt: Jwt): ConsentResponse = consentService.getMine(jwt.userId())

    @PutMapping
    fun agree(
        @AuthenticationPrincipal jwt: Jwt,
        @Valid @RequestBody request: ConsentRequest
    ): ConsentResponse = consentService.agree(jwt.userId(), request)

    @PutMapping("/analytics")
    fun changeAnalytics(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: AnalyticsConsentRequest
    ): ConsentResponse = consentService.changeAnalytics(jwt.userId(), request.isAgreed)
}
