package com.neup.server.common

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class ErrorTestController {

    @GetMapping("/api/v1/test/errors/api")
    fun throwApiException(): Unit = throw ApiException(ErrorCode.NOT_FOUND)

    @GetMapping("/api/v1/test/errors/unexpected")
    fun throwUnexpectedException(): Unit = throw IllegalStateException("테스트 예외")

    @PostMapping("/api/v1/test/errors/validation")
    fun validate(@Valid @RequestBody request: ErrorTestRequest): ErrorTestRequest = request
}

data class ErrorTestRequest(
    @field:NotBlank
    @field:Size(max = 10)
    val name: String
)
