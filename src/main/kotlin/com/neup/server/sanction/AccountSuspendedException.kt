package com.neup.server.sanction

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode

class AccountSuspendedException(val violatedRule: ViolatedRule?) : ApiException(ErrorCode.ACCOUNT_SUSPENDED)
