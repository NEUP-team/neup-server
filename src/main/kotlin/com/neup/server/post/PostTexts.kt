package com.neup.server.post

object PostTexts {

    fun of(subjectName: String, reason: String, nextStep: String?, guideTitles: List<String>): List<String> =
        (listOf(subjectName, reason, nextStep.orEmpty()) + guideTitles)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}
