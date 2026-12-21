package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import java.util.UUID
import kotlin.test.assertEquals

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
}
