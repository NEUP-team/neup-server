package com.neup.server.sanction

import java.time.Instant

data class SanctionResponse(
    val writeSuspendedUntil: Instant?,
    val writeSuspensionReason: WriteSuspensionReason?,
    val violatedRule: ViolatedRule?
)
