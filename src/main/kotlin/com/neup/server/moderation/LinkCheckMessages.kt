package com.neup.server.moderation

// 목록에 없는 주소면 빈 객체({})가 옵니다.
data class LinkCheckResponse(val threat: LinkThreat?)

data class LinkThreat(val threatTypes: List<String>?)
