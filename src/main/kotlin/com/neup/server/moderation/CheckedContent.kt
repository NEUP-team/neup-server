package com.neup.server.moderation

// 검사를 거쳤다는 표시입니다. 글과 댓글을 저장하는 함수가 이 값을 받아, 검사를 빠뜨리고 저장하지 못하게 합니다.
data class CheckedContent(val flag: ContentFlag?) {

    companion object {
        val CLEAN = CheckedContent(null)
    }
}

data class ContentFlag(
    val isFullyChecked: Boolean,
    val reasons: List<String>,
    val content: String
)
