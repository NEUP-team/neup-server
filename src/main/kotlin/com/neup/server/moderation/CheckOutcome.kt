package com.neup.server.moderation

enum class CheckLevel {
    PASS,
    REVIEW,
    BLOCK
}

data class CheckOutcome(
    val level: CheckLevel,
    val reasons: List<String>,
    val isFullyChecked: Boolean = true
) {
    companion object {
        val PASS = CheckOutcome(CheckLevel.PASS, emptyList())
    }
}
