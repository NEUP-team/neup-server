package com.neup.server.user

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "neup.withdrawal")
data class WithdrawalProperties(
    val maxWithdrawalsPerMinute: Int
)
