package com.neup.server.user

data class UserResponse(
    val id: Long,
    val nickname: String?
) {
    companion object {
        fun from(user: User): UserResponse = UserResponse(user.id, user.nickname)
    }
}
