package com.neup.server.user

import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class UpdateNicknameRequest(
    @field:Size(min = 2, max = 12)
    // 한글·영문·숫자·밑줄만 받아, 보이지 않는 문자나 비슷하게 생긴 문자로 다른 사람을 흉내 내는 닉네임을 막습니다.
    @field:Pattern(regexp = "^[가-힣a-zA-Z0-9_]+$")
    val nickname: String
)
