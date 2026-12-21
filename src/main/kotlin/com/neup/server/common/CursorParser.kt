package com.neup.server.common

object CursorParser {

    fun parseId(cursor: String?): Long? {
        if (cursor == null) return null
        val cursorId = cursor.toLongOrNull() ?: throw ApiException(ErrorCode.INVALID_REQUEST)
        if (cursorId <= 0) throw ApiException(ErrorCode.INVALID_REQUEST)
        return cursorId
    }
}
