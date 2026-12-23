package com.neup.server.common.ratelimit

data class BlockTarget(
    val type: BlockTargetType,
    val value: String
)

enum class BlockTargetType {
    IP,
    USER
}
