package com.neup.server.post

import com.neup.server.user.User

data class PostAuthorResponse(
    val id: Long,
    val nickname: String
) {
    companion object {
        // 닉네임을 정한 사람만 글을 올릴 수 있고 닉네임은 다시 비울 수 없어, 비어 있는 경우는 없습니다.
        fun from(user: User): PostAuthorResponse = PostAuthorResponse(user.id, user.nickname.orEmpty())
    }
}
