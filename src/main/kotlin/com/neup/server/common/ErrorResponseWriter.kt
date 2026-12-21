package com.neup.server.common

import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// 필터처럼 @RestControllerAdvice에 닿기 전에 끝나는 응답도 같은 { code, message } 형태로 쓰기 위해서입니다.
@Component
class ErrorResponseWriter(private val jsonMapper: JsonMapper) {

    fun write(response: HttpServletResponse, errorCode: ErrorCode) {
        response.status = errorCode.status.value()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        jsonMapper.writeValue(response.outputStream, ErrorResponse.from(errorCode))
    }
}
