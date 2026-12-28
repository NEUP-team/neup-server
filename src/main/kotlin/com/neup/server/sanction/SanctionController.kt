package com.neup.server.sanction

import com.neup.server.auth.userId
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/users/me/sanction")
class SanctionController(private val sanctionService: SanctionService) {

    @GetMapping
    fun getMySanction(@AuthenticationPrincipal jwt: Jwt): SanctionResponse = sanctionService.getMine(jwt.userId())
}
