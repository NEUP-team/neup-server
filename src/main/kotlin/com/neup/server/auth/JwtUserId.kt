package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import org.springframework.security.oauth2.jwt.Jwt

fun Jwt.userId(): Long = subject?.toLongOrNull() ?: throw ApiException(ErrorCode.UNAUTHORIZED)
