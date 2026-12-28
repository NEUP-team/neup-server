package com.neup.server.user

import com.neup.server.TestcontainersConfiguration
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class UserServiceTest(@Autowired private val userService: UserService) {

    @Test
    fun `같은 제공자의 같은 고유 ID면 같은 사용자를 돌려준다`() {
        val providerUserId = UUID.randomUUID().toString()

        assertEquals(
            userService.findOrCreate(AuthProvider.GOOGLE, providerUserId),
            userService.findOrCreate(AuthProvider.GOOGLE, providerUserId)
        )
    }

    @Test
    fun `제공자가 다르면 고유 ID가 같아도 다른 사용자다`() {
        val providerUserId = UUID.randomUUID().toString()

        val googleUser = userService.findOrCreate(AuthProvider.GOOGLE, providerUserId).id
        val kakaoUser = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id

        assertEquals(false, googleUser == kakaoUser)
    }

    @Test
    fun `내 닉네임을 같은 값으로 다시 정해도 중복으로 보지 않는다`() {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        val nickname = uniqueNickname()
        userService.changeNickname(userId, nickname)

        assertEquals(nickname, userService.changeNickname(userId, nickname).nickname)
    }

    @Test
    fun `다른 사람이 쓰는 닉네임이면 NICKNAME_DUPLICATED를 던진다`() {
        val nickname = uniqueNickname()
        userService.changeNickname(userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id, nickname)
        val otherUserId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id

        val error = assertFailsWith<ApiException> { userService.changeNickname(otherUserId, nickname) }
        assertEquals(ErrorCode.NICKNAME_DUPLICATED, error.errorCode)
    }

    @Test
    fun `여러 사람이 동시에 같은 닉네임을 정하면 한 명만 되고 나머지는 NICKNAME_DUPLICATED다`() {
        val nickname = uniqueNickname()
        val userIds = List(8) { userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id }
        val executor = Executors.newFixedThreadPool(8)
        val tasks = userIds.map { userId -> Callable { runCatching { userService.changeNickname(userId, nickname) } } }

        val results = executor.invokeAll(tasks).map { it.get() }
        executor.shutdown()

        assertEquals(1, results.count { it.isSuccess })
        val errorCodes = results.mapNotNull { it.exceptionOrNull() }.map { (it as? ApiException)?.errorCode }
        assertEquals(List(7) { ErrorCode.NICKNAME_DUPLICATED }, errorCodes)
    }

    @Test
    fun `없는 사용자면 UNAUTHORIZED를 던진다`() {
        val error = assertFailsWith<ApiException> { userService.getMe(Long.MAX_VALUE) }
        assertEquals(ErrorCode.UNAUTHORIZED, error.errorCode)
    }

    private fun uniqueNickname(): String = "n" + UUID.randomUUID().toString().replace("-", "").take(10)
}
