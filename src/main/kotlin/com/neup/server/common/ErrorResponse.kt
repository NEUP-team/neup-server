package com.neup.server.common

data class ErrorResponse(
    val code: String,
    val message: String
) {
    companion object {
        fun from(errorCode: ErrorCode): ErrorResponse = ErrorResponse(code = errorCode.name, message = errorCode.message)
    }
}
