package com.neup.server

import com.neup.server.auth.RefreshToken
import com.neup.server.auth.RefreshTokenRepository
import com.neup.server.auth.TokenHasher
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class CleanupAfterRestartTest(
    @Autowired private val connection: JdbcConnectionDetails,
    @Autowired private val userService: UserService,
    @Autowired private val refreshTokenRepository: RefreshTokenRepository,
    @Autowired private val jdbcTemplate: JdbcTemplate
) {

    @Test
    fun `서버가 꺼져 있던 동안 밀린 만료 토큰과 끝난 차단은 다시 켜지면 지운다`() {
        val now = Instant.now()
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        saveToken(userId, expiresAt = now.minus(Duration.ofDays(3)))
        val activeHash = saveToken(userId, expiresAt = now.plus(Duration.ofDays(3)))
        insertBlock("203.0.113.1", endedDaysAgo = 31)
        insertBlock("203.0.113.2", endedDaysAgo = 29)

        startServer().use {
            waitUntil { tokenHashes(userId).size == 1 && blockedTargets().size == 1 }
        }

        assertEquals(listOf(activeHash), tokenHashes(userId))
        assertEquals(listOf("203.0.113.2"), blockedTargets())
    }

    private fun startServer() = SpringApplicationBuilder(NeupServerApplication::class.java).run(
        "--server.port=0",
        "--spring.datasource.url=${connection.jdbcUrl}",
        "--spring.datasource.username=${connection.username}",
        "--spring.datasource.password=${connection.password}"
    )

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = Instant.now().plusSeconds(10)
        while (!condition() && Instant.now().isBefore(deadline)) Thread.sleep(50)
    }

    private fun saveToken(userId: Long, expiresAt: Instant): String {
        val hash = TokenHasher.hash(TokenHasher.newToken())
        refreshTokenRepository.save(RefreshToken(userId, hash, expiresAt, expiresAt.minus(Duration.ofDays(14))))
        return hash
    }

    private fun insertBlock(target: String, endedDaysAgo: Int) {
        jdbcTemplate.update(
            "insert into request_blocks (target_type, target, expires_at) values ('IP', ?, now() - make_interval(days => ?))",
            target,
            endedDaysAgo
        )
    }

    private fun tokenHashes(userId: Long): List<String> =
        refreshTokenRepository.findAllByUserIdOrderByCreatedAtDesc(userId).map { it.tokenHash }

    private fun blockedTargets(): List<String?> = jdbcTemplate.queryForList(
        "select target from request_blocks where target like '203.0.113.%'",
        String::class.java
    )
}
