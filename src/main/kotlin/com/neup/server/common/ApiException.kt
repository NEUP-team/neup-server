package com.neup.server.common

open class ApiException(val errorCode: ErrorCode) : RuntimeException(errorCode.message)
