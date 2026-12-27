package com.neup.server.moderation

import com.fasterxml.jackson.annotation.JsonProperty

data class ModerateRequest(
    val document: Document,
    // 시험한 모델입니다. 다른 모델은 점수의 뜻이 달라 기준을 다시 정해야 합니다.
    val modelVersion: String = "MODEL_VERSION_1"
)

data class Document(
    val content: String,
    val type: String = "PLAIN_TEXT",
    val languageCode: String = "ko"
)

data class ModerateResponse(val moderationCategories: List<ModerationCategory>?)

data class ModerationCategory(
    val name: String,
    val confidence: Double
)

data class TokenResponse(
    @JsonProperty("access_token")
    val value: String,

    @JsonProperty("expires_in")
    val expiresInSeconds: Long
)
