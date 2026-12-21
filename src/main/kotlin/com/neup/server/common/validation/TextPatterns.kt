package com.neup.server.common.validation

object TextPatterns {
    // 제어 문자와 줄 나눔 문자, 글자 방향을 바꿔 다른 글처럼 보이게 하는 문자를 막습니다.
    private const val FORBIDDEN = "\\p{Cc}\\u2028\\u2029\\u202A-\\u202E\\u2066-\\u2069"

    const val SINGLE_LINE = "^[^$FORBIDDEN]*$"

    const val MULTI_LINE = "^(?:[^$FORBIDDEN]|\\n)*$"
}
