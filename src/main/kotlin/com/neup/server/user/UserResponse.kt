package com.neup.server.user

data class UserResponse(
    val id: Long,
    val nickname: String?,
    val isNicknameConfirmed: Boolean
) {
    companion object {
        fun from(user: User): UserResponse =
            UserResponse(
                id = user.id,
                nickname = user.nickname,
                isNicknameConfirmed = user.nickname != null && !user.hasTemporaryNickname
            )
    }
}
