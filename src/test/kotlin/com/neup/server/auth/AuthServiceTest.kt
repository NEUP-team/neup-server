package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class AuthServiceTest(
    @Autowired private val authService: AuthService,
    @Autowired private val userService: UserService,
    @Autowired private val refreshTokenRepository: RefreshTokenRepository,
    @Autowired private val transactionTemplate: TransactionTemplate
) {

    @Test
    fun `한 사람의 리프레시 토큰이 한도를 넘으면 가장 오래된 것부터 지운다`() {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        val first = authService.issueRefreshToken(userId)
        repeat(10) { authService.issueRefreshToken(userId) }

        val stored = refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
        assertEquals(10, stored.size)
        assertEquals(false, stored.any { it.tokenHash == TokenHasher.hash(first) })
    }

    @Test
    fun `재발급으로 쓴 토큰은 로그인 수 한도에 세지 않는다`() {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        val otherDevice = authService.issueRefreshToken(userId)
        var current = authService.issueRefreshToken(userId)
        repeat(15) { current = authService.refresh(current).refreshToken }

        assertEquals(200, refreshStatus(otherDevice))
    }

    @Test
    fun `토큰 정리는 만료된 것만 지우고 쓸 수 있는 것과 며칠 전에 쓴 것은 남긴다`() {
        val userId = newUserId()
        val active = authService.issueRefreshToken(userId)
        val expired = saveToken(userId, expiresAt = daysAgo(1))
        val expiredAfterUse = saveToken(userId, expiresAt = daysAgo(1), usedAt = daysAgo(2))
        val used = saveToken(userId, expiresAt = daysAgo(-1), usedAt = daysAgo(13))

        authService.deleteExpiredRefreshTokens()

        assertNull(findStored(expired))
        assertNull(findStored(expiredAfterUse))
        assertNotNull(findStored(active))
        assertNotNull(findStored(used))
    }

    @Test
    fun `정리가 돈 뒤에도 며칠 전에 쓴 토큰이 다시 오면 그 사람의 로그인을 모두 끊는다`() {
        val userId = newUserId()
        val stolen = saveToken(userId, expiresAt = daysAgo(-10), usedAt = daysAgo(3))
        val attackerToken = authService.issueRefreshToken(userId)
        authService.deleteExpiredRefreshTokens()

        assertEquals(401, refreshStatus(stolen))
        assertEquals(401, refreshStatus(attackerToken))
        assertEquals(emptyList(), refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId))
    }

    @Test
    fun `다른 요청이 잠근 토큰은 기다리지 않고 건너뛰고 다음 정리에서 지운다`() {
        val userId = newUserId()
        val locked = saveToken(userId, expiresAt = daysAgo(1))
        val unlocked = saveToken(userId, expiresAt = daysAgo(1))

        transactionTemplate.executeWithoutResult {
            refreshTokenRepository.findByTokenHash(TokenHasher.hash(locked))
            CompletableFuture.supplyAsync { authService.deleteExpiredRefreshTokens() }.get(3, TimeUnit.SECONDS)
        }
        assertNotNull(findStored(locked))
        assertNull(findStored(unlocked))

        authService.deleteExpiredRefreshTokens()
        assertNull(findStored(locked))
    }

    @Test
    fun `두 인스턴스가 동시에 정리해도 만료된 것만 모두 지운다`() {
        val userId = newUserId()
        val active = authService.issueRefreshToken(userId)
        insertTokens(userId, count = 3000, expiresAt = daysAgo(1), usedAt = null)
        val start = CountDownLatch(1)

        Executors.newFixedThreadPool(2).use { instances ->
            val cleanups = List(2) {
                instances.submit<Int> {
                    start.await()
                    authService.deleteExpiredRefreshTokens()
                }
            }
            start.countDown()
            cleanups.forEach { it.get(30, TimeUnit.SECONDS) }
        }
        authService.deleteExpiredRefreshTokens()

        val remaining = refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
        assertEquals(listOf(TokenHasher.hash(active)), remaining.map { it.tokenHash })
    }

    @Test
    fun `쓴 토큰은 한 사람당 상한까지만 남기고 하루 안에 쓴 것과 다른 사람 것은 지우지 않는다`() {
        val userId = newUserId()
        val otherUserId = newUserId()
        val oldest = saveToken(userId, expiresAt = daysAgo(-1), usedAt = daysAgo(5))
        insertTokens(userId, count = 1000, expiresAt = daysAgo(-10), usedAt = daysAgo(2))
        insertTokens(userId, count = 1100, expiresAt = daysAgo(-13), usedAt = Instant.now().minusSeconds(3600))
        insertTokens(otherUserId, count = 1001, expiresAt = daysAgo(-10), usedAt = daysAgo(2))

        authService.issueRefreshToken(userId)

        assertNull(findStored(oldest))
        assertEquals(2101, refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId).size)
        assertEquals(1001, refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(otherUserId).size)
    }

    private fun newUserId(): Long = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id

    private fun daysAgo(days: Long): Instant = Instant.now().minus(Duration.ofDays(days))

    private fun saveToken(userId: Long, expiresAt: Instant, usedAt: Instant? = null): String {
        val rawToken = TokenHasher.newToken()
        val token = RefreshToken(userId, TokenHasher.hash(rawToken), expiresAt, expiresAt.minus(Duration.ofDays(14)))
        if (usedAt != null) token.markUsed(usedAt)
        refreshTokenRepository.save(token)
        return rawToken
    }

    private fun insertTokens(userId: Long, count: Int, expiresAt: Instant, usedAt: Instant?) {
        val tokens = List(count) {
            RefreshToken(userId, TokenHasher.hash(TokenHasher.newToken()), expiresAt, expiresAt).apply {
                if (usedAt != null) markUsed(usedAt)
            }
        }
        refreshTokenRepository.saveAll(tokens)
    }

    private fun refreshStatus(token: String): Int =
        runCatching { authService.refresh(token) }.fold({ 200 }, { 401 })

    private fun findStored(rawToken: String): RefreshToken? =
        refreshTokenRepository.findAll().firstOrNull { it.tokenHash == TokenHasher.hash(rawToken) }
}
