package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class AuthServiceTest(
    @Autowired private val authService: AuthService,
    @Autowired private val userService: UserService,
    @Autowired private val refreshTokenRepository: RefreshTokenRepository
) {

    @Test
    fun `한 사람의 리프레시 토큰이 한도를 넘으면 가장 오래된 것부터 지운다`() {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString())
        val first = authService.issueRefreshToken(userId)
        repeat(10) { authService.issueRefreshToken(userId) }

        val stored = refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
        assertEquals(10, stored.size)
        assertEquals(false, stored.any { it.tokenHash == TokenHasher.hash(first) })
    }

    @Test
    fun `재발급으로 쓴 토큰은 로그인 수 한도에 세지 않는다`() {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString())
        val otherDevice = authService.issueRefreshToken(userId)
        var current = authService.issueRefreshToken(userId)
        repeat(15) { current = authService.refresh(current).refreshToken }

        assertEquals(200, refreshStatus(otherDevice))
    }

    @Test
    fun `오래된 토큰 정리는 만료된 것과 하루 넘게 지난 쓴 것만 지운다`() {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString())
        val active = authService.issueRefreshToken(userId)
        val expiredRaw = TokenHasher.newToken()
        val past = Instant.now().minus(Duration.ofDays(15))
        refreshTokenRepository.save(RefreshToken(userId, TokenHasher.hash(expiredRaw), past.plus(Duration.ofDays(14)), past))

        authService.deleteStaleRefreshTokens()

        assertNull(findStored(expiredRaw))
        assertNotNull(findStored(active))
    }

    private fun refreshStatus(token: String): Int =
        runCatching { authService.refresh(token) }.fold({ 200 }, { 401 })

    private fun findStored(rawToken: String): RefreshToken? =
        refreshTokenRepository.findAll().firstOrNull { it.tokenHash == TokenHasher.hash(rawToken) }
}
