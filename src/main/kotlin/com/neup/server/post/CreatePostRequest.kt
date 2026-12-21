package com.neup.server.post

import com.neup.server.common.validation.HttpUrl
import com.neup.server.common.validation.TextPatterns
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class CreatePostRequest(
    @field:NotBlank
    @field:Size(max = 30)
    @field:Pattern(regexp = TextPatterns.SINGLE_LINE)
    val subjectName: String,

    val category: PostCategory,

    @field:NotBlank
    @field:Size(max = 200)
    @field:Pattern(regexp = TextPatterns.MULTI_LINE)
    val reason: String,

    @field:Size(max = 3)
    @field:Valid
    val starters: List<CreatePostStarterRequest> = emptyList(),

    @field:Size(max = 60)
    @field:Pattern(regexp = TextPatterns.SINGLE_LINE)
    val nextStep: String? = null,

    @field:Size(max = 3)
    val hooks: Set<PostHook> = emptySet()
)

data class CreatePostStarterRequest(
    val kind: PostStarterKind,

    @field:NotBlank
    @field:Size(max = 40)
    @field:Pattern(regexp = TextPatterns.SINGLE_LINE)
    val title: String,

    @field:Size(max = 2000)
    @field:Pattern(regexp = TextPatterns.SINGLE_LINE)
    @field:HttpUrl
    val url: String
)
