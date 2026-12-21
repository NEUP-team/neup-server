package com.neup.server.comment

import com.neup.server.common.validation.TextPatterns
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class CreateCommentRequest(
    @field:NotBlank
    @field:Size(max = 200)
    @field:Pattern(regexp = TextPatterns.MULTI_LINE)
    val content: String
)
