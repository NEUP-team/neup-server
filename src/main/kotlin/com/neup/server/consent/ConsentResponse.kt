package com.neup.server.consent

import java.time.Instant

data class ConsentResponse(
    val termsVersion: Int,
    val isRequired: Boolean,
    val termsAgreedAt: Instant?,
    val isAnalyticsAgreed: Boolean
)
