package com.neup.server.moderation

import com.fasterxml.jackson.annotation.JsonInclude

// AI에 보내는 전부입니다. 누가 썼는지와 링크 주소는 넣지 않습니다. 필드 이름은 판단 기준 파일에 적은 이름과 같아야 합니다.
@JsonInclude(JsonInclude.Include.NON_EMPTY)
data class AiCheckInput(
    val subject: String,
    val reason: String,
    val nextStep: String? = null,
    val guides: List<String> = emptyList(),
    val comment: String? = null
)
