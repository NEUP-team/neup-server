package com.neup.server.user

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class TemporaryNicknameTest(
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val jdbcTemplate: JdbcTemplate
) {

    @MockitoBean
    private lateinit var randomNicknameGenerator: RandomNicknameGenerator

    @Test
    fun `대소문자만 다른 닉네임과도 겹치면 다른 닉네임으로 다시 만든다`() {
        val taken = uniqueNickname()
        val free = uniqueNickname()
        given(randomNicknameGenerator.generate()).willReturn(taken, taken.uppercase(), free)
        newUserId()

        val userId = newUserId()

        assertEquals(free, userService.getMe(userId).nickname)
    }

    @Test
    fun `막은 닉네임은 대소문자가 달라도 임의 닉네임으로 붙이지 않고, 허용한 닉네임은 붙인다`() {
        val blocked = uniqueNickname()
        val allowed = uniqueNickname()
        jdbcTemplate.update("insert into blocked_nicknames (nickname) values (?)", blocked)
        jdbcTemplate.update("insert into blocked_nicknames (nickname, is_allowed) values (?, true)", allowed)
        given(randomNicknameGenerator.generate()).willReturn(blocked, blocked.uppercase(), allowed)

        val userId = newUserId()

        assertEquals(allowed, userService.getMe(userId).nickname)
    }

    @Test
    fun `계속 겹치면 정한 횟수만 시도하고 닉네임 없는 사용자를 남기지 않는다`() {
        given(randomNicknameGenerator.generate()).willReturn(uniqueNickname())
        newUserId()
        val providerUserId = UUID.randomUUID().toString()

        assertFailsWith<IllegalStateException> { userService.findOrCreate(AuthProvider.GOOGLE, providerUserId) }

        assertNull(userRepository.findByProviderAndProviderUserId(AuthProvider.GOOGLE, providerUserId))
        verify(randomNicknameGenerator, times(11)).generate()
    }

    @Test
    fun `다시 로그인해도 정한 닉네임을 바꾸지 않는다`() {
        given(randomNicknameGenerator.generate()).willAnswer { uniqueNickname() }
        val providerUserId = UUID.randomUUID().toString()
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, providerUserId).id
        val chosen = userService.changeNickname(userId, uniqueNickname())

        userService.findOrCreate(AuthProvider.GOOGLE, providerUserId)

        assertEquals(chosen, userService.getMe(userId))
    }

    @Test
    fun `같은 계정이 동시에 가입하면 한 번만 만들고 나머지는 null을 받는다`() {
        given(randomNicknameGenerator.generate()).willAnswer { uniqueNickname() }
        val account = SocialAccount(AuthProvider.GOOGLE, UUID.randomUUID().toString())

        val userIds = runTogether { userService.create(account) }

        assertEquals(1, userIds.filterNotNull().size)
        assertEquals(LoginUser(userIds.filterNotNull().single(), isRestored = false), userService.findForLogin(account))
    }

    @Test
    fun `동시에 가입한 사람들이 같은 닉네임을 뽑아도 서로 다른 닉네임이 된다`() {
        val shared = uniqueNickname()
        val isFirst = ThreadLocal.withInitial { true }
        given(randomNicknameGenerator.generate()).willAnswer {
            if (isFirst.get()) shared.also { isFirst.set(false) } else uniqueNickname()
        }

        val nicknames = runTogether { userService.getMe(newUserId()).nickname }

        assertEquals(CONCURRENT_LOGINS, nicknames.toSet().size)
        assertEquals(1, nicknames.count { it == shared })
    }

    private fun <T> runTogether(block: () -> T): List<T> {
        val barrier = CyclicBarrier(CONCURRENT_LOGINS)
        return Executors.newFixedThreadPool(CONCURRENT_LOGINS).use { executor ->
            val tasks = List(CONCURRENT_LOGINS) {
                Callable {
                    barrier.await()
                    block()
                }
            }
            executor.invokeAll(tasks).map { it.get() }
        }
    }

    private fun newUserId(): Long = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id

    private fun uniqueNickname(): String = "n" + UUID.randomUUID().toString().replace("-", "").take(10)

    companion object {
        private const val CONCURRENT_LOGINS = 4
    }
}
