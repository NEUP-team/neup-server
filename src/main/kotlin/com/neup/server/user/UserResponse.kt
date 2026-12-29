package com.neup.server.user

import java.time.Instant

data class UserResponse(
    val id: Long,
    val nickname: String?,
    val isNicknameConfirmed: Boolean,
    val nicknameChangeableAt: Instant?
) {
    companion object {
        fun from(user: User, nicknameChangeableAt: Instant?): UserResponse =
            UserResponse(
                id = user.id,
                nickname = user.nickname,
                isNicknameConfirmed = user.nickname != null && !user.hasTemporaryNickname,
                nicknameChangeableAt = nicknameChangeableAt
            )
    }
}
