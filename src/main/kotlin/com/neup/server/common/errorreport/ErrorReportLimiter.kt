package com.neup.server.common.errorreport

import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDate

@Component
class ErrorReportLimiter(
    private val properties: ErrorReportProperties,
    private val clock: Clock
) {

    private val counts = mutableMapOf<String, Int>()
    private var date = LocalDate.EPOCH
    private var total = 0

    @Synchronized
    fun tryAcquire(errorKey: String): Boolean {
        val today = LocalDate.ofInstant(clock.instant(), clock.zone)
        if (today != date) {
            date = today
            total = 0
            counts.clear()
        }
        val count = counts[errorKey] ?: 0
        if (total >= properties.maxErrorsPerDay || count >= properties.maxSameErrorsPerDay) return false
        total++
        counts[errorKey] = count + 1
        return true
    }
}
