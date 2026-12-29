package com.neup.server.moderation

import com.fasterxml.jackson.annotation.JsonProperty

data class AiCheckRequest(
    val system: String,
    val messages: List<AiCheckMessage>,

    // 답은 한 낱말이지만, 답하기 전에 생각한 양도 여기에 듭니다. 한 번에 나갈 수 있는 비용의 상한입니다.
    @JsonProperty("max_tokens")
    val maxTokens: Int = 1024,

    @JsonProperty("output_config")
    val outputConfig: OutputConfig = OutputConfig(),

    @JsonProperty("anthropic_version")
    val anthropicVersion: String = "vertex-2023-10-16"
)

data class AiCheckMessage(
    val content: String,
    val role: String = "user"
)

data class OutputConfig(val effort: String = "low")

data class AiCheckResponse(
    val content: List<ContentBlock>?,

    @JsonProperty("stop_reason")
    val stopReason: String?
)

data class ContentBlock(
    val type: String?,
    val text: String?
)
