package com.neup.server.consent

import jakarta.validation.constraints.AssertTrue

data class ConsentRequest(
    val termsVersion: Int,
    @field:AssertTrue
    val isOver14: Boolean,
    @field:AssertTrue
    val isTermsAgreed: Boolean,
    val isAnalyticsAgreed: Boolean
)
