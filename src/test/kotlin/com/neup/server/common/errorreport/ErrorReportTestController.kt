package com.neup.server.common.errorreport

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class ErrorReportTestController {

    @GetMapping("/api/v1/test/error-report/leak/{id}")
    fun throwWithCause(@PathVariable id: String): Unit =
        throw IllegalStateException("값: $id", IllegalArgumentException("원인: $id"))

    @GetMapping("/api/v1/test/error-report/leak-request/{id}")
    fun throwWithRequest(@PathVariable id: String): Unit =
        throw IllegalStateException("값: $id", IllegalArgumentException("원인: $id"))

    @GetMapping("/api/v1/test/error-report/repeated")
    fun throwRepeated(): Unit = throw IllegalStateException("반복")

    @GetMapping("/api/v1/test/error-report/unavailable")
    fun throwUnavailable(): Unit = throw IllegalStateException("전송 실패")

    @GetMapping("/api/v1/test/error-report/slow")
    fun throwSlow(): Unit = throw IllegalStateException("느린 전송")
}
