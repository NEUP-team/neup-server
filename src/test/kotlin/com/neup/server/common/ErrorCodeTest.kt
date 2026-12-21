package com.neup.server.common

import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatusCode
import kotlin.test.assertEquals

class ErrorCodeTest {

    @Test
    fun `같은 상태의 코드가 있으면 그 코드를 고른다`() {
        assertEquals(ErrorCode.METHOD_NOT_ALLOWED, ErrorCode.from(HttpStatusCode.valueOf(405)))
    }

    @Test
    fun `같은 상태가 없는 4xx는 INVALID_REQUEST를 고른다`() {
        assertEquals(ErrorCode.INVALID_REQUEST, ErrorCode.from(HttpStatusCode.valueOf(406)))
    }

    @Test
    fun `같은 상태가 없는 5xx는 INTERNAL_SERVER_ERROR를 고른다`() {
        assertEquals(ErrorCode.INTERNAL_SERVER_ERROR, ErrorCode.from(HttpStatusCode.valueOf(503)))
    }
}
