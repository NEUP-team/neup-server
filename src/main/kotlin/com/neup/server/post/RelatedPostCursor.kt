package com.neup.server.post

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode

data class RelatedPostCursor(
    val sharedHookCount: Long,
    val postId: Long
) {
    fun toValue(): String = "$sharedHookCount$SEPARATOR$postId"

    companion object {
        private const val SEPARATOR = "_"
        private val PATTERN = Regex("([1-9][0-9]*)$SEPARATOR([1-9][0-9]*)")

        fun parse(cursor: String?): RelatedPostCursor? {
            if (cursor == null) return null
            val match = PATTERN.matchEntire(cursor) ?: throw ApiException(ErrorCode.INVALID_REQUEST)
            val sharedHookCount = match.groupValues[1].toLongOrNull() ?: throw ApiException(ErrorCode.INVALID_REQUEST)
            val postId = match.groupValues[2].toLongOrNull() ?: throw ApiException(ErrorCode.INVALID_REQUEST)
            return RelatedPostCursor(sharedHookCount, postId)
        }
    }
}