package com.neup.server.report

import com.neup.server.common.validation.TextPatterns
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class ReportRequest(
    val reason: ReportReason,

    @field:Size(max = 200)
    @field:Pattern(regexp = TextPatterns.MULTI_LINE)
    val detail: String? = null
)
