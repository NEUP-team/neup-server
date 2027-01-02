package com.neup.server.report

data class ReportReasonCount(
    val reason: ReportReason,
    val count: Long,
    val countedCount: Long
)
