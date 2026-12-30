package com.neup.server.sanction

import java.time.Instant

data class WriteSuspension(
    val until: Instant,
    val reason: WriteSuspensionReason,
    val violatedRule: ViolatedRule?
)

enum class WriteSuspensionReason {
    CONTENT_REMOVED,
    REPEATED_BLOCK
}
