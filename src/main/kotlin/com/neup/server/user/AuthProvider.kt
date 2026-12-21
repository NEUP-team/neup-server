package com.neup.server.user

enum class AuthProvider(val registrationId: String) {
    KAKAO("kakao"),
    GOOGLE("google");

    companion object {
        fun fromRegistrationId(registrationId: String): AuthProvider =
            entries.firstOrNull { it.registrationId == registrationId }
                ?: throw IllegalArgumentException("지원하지 않는 로그인 제공자: $registrationId")
    }
}
