package com.neup.server.report

data class MyReportListResponse(
    val items: List<MyReportResponse>,
    val nextCursor: String?
)
