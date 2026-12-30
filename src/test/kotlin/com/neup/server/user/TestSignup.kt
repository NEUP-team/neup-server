package com.neup.server.user

// 동의 과정이 필요 없는 테스트에서 회원을 바로 만듭니다.
fun UserService.findOrCreate(provider: AuthProvider, providerUserId: String): LoginUser {
    val account = SocialAccount(provider, providerUserId)
    findForLogin(account)?.let { return it }
    create(account)?.let { return LoginUser(it, isRestored = false) }
    return checkNotNull(findForLogin(account))
}
