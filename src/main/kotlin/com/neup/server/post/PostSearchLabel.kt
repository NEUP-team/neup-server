package com.neup.server.post

// 검색어의 단어 하나와, 그 단어가 한글 이름에 맞은 종류나 포인트의 값입니다.
data class PostSearchLabel(
    val word: String,
    val value: String
) {
    companion object {
        // 한 글자는 "위"처럼 다른 뜻으로 적은 것이 많아 찾지 않습니다.
        private const val MIN_WORD_LENGTH = 2
        private val LABELS = PostCategory.entries.map { it.label to it.name } + PostHook.entries.map { it.label to it.name }

        fun of(words: List<String>): List<PostSearchLabel> =
            words.filter { it.length >= MIN_WORD_LENGTH }.flatMap { word ->
                LABELS.filter { (label, _) -> matches(label, word) }.map { (_, value) -> PostSearchLabel(word, value) }
            }

        // 이름 안의 단어가 시작하는 곳에서만 맞춥니다. 아무 데나 맞추면 "으로"가 "손으로 만드는 재미"에 맞습니다.
        private fun matches(label: String, word: String): Boolean {
            val labelWords = label.split(' ')
            return labelWords.indices.any { labelWords.drop(it).joinToString("").startsWith(word) }
        }
    }
}
