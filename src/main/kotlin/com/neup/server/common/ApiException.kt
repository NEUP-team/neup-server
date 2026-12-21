package com.neup.server.common

class ApiException(val errorCode: ErrorCode) : RuntimeException(errorCode.message)
