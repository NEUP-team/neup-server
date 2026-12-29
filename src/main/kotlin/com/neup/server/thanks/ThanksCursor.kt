package com.neup.server.thanks

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import java.time.Instant
import java.time.temporal.ChronoUnit

// 보낸 줄에는 번호가 없어 보낸 시각과 글 번호로 자리를 정합니다. DB가 시각을 마이크로초까지 저장하므로 같은 단위를 씁니다.
data class ThanksCursor(
    val createdAt: Instant,
    val postId: Long
) {
    fun toValue(): String = "${ChronoUnit.MICROS.between(Instant.EPOCH, createdAt)}$SEPARATOR$postId"

    companion object {
        private const val SEPARATOR = "_"
        private val PATTERN = Regex("([1-9][0-9]*)$SEPARATOR([1-9][0-9]*)")
        private val LATEST = Instant.parse("9999-12-31T00:00:00Z")
        val FIRST_PAGE = ThanksCursor(LATEST, Long.MAX_VALUE)

        fun parse(cursor: String?): ThanksCursor {
            if (cursor == null) return FIRST_PAGE
            val match = PATTERN.matchEntire(cursor) ?: throw ApiException(ErrorCode.INVALID_REQUEST)
            val micros = match.groupValues[1].toLongOrNull() ?: throw ApiException(ErrorCode.INVALID_REQUEST)
            val postId = match.groupValues[2].toLongOrNull() ?: throw ApiException(ErrorCode.INVALID_REQUEST)
            val createdAt = Instant.EPOCH.plus(micros, ChronoUnit.MICROS)
            // DB가 다룰 수 없는 먼 시각이 들어와 500이 되지 않게 막습니다.
            if (createdAt > LATEST) throw ApiException(ErrorCode.INVALID_REQUEST)
            return ThanksCursor(createdAt, postId)
        }
    }
}
