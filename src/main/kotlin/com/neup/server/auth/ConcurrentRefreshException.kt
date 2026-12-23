package com.neup.server.auth

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode

class ConcurrentRefreshException : ApiException(ErrorCode.INVALID_REFRESH_TOKEN)
