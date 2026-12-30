package com.neup.server.common

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.RefreshTokenCleanup
import com.neup.server.auth.TokenHasher
import com.neup.server.common.ratelimit.RequestBlockCleanup
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@SpringBootTest
@Import(TestcontainersConfiguration::class)
@ExtendWith(OutputCaptureExtension::class)
class CleanupTimeoutTest(
    @Autowired private val requestBlockCleanup: RequestBlockCleanup,
    @Autowired private val refreshTokenCleanup: RefreshTokenCleanup,
    @Autowired private val userService: UserService,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val transactionTemplate: TransactionTemplate
) {

    @Test
    fun `차단 정리가 시간 제한을 넘겨도 바로 한 번 더 해서 지운다`(output: CapturedOutput) {
        insertExpiredBlock("198.51.100.101")

        whileLocked("request_blocks", lockMillis = 4500) { requestBlockCleanup.deleteExpiredBlocks() }

        assertEquals(0, countBlocks("198.51.100.101"))
        assertContains(output.out, "끝난 차단 정리가 실패해 한 번 더 시도함")
    }

    @Test
    fun `토큰 정리가 시간 제한을 넘겨도 바로 한 번 더 해서 지운다`(output: CapturedOutput) {
        val tokenHash = insertExpiredToken()

        whileLocked("refresh_tokens", lockMillis = 7000) { refreshTokenCleanup.deleteExpiredRefreshTokens() }

        assertEquals(0, countTokens(tokenHash))
        assertContains(output.out, "만료된 로그인 토큰 정리가 실패해 한 번 더 시도함")
    }

    @Test
    fun `두 번 모두 시간 제한을 넘기면 예외를 내고 다음 정리에서 지운다`() {
        insertExpiredBlock("198.51.100.102")

        whileLocked("request_blocks", lockMillis = 9000) {
            assertFailsWith<DataAccessException> { requestBlockCleanup.deleteExpiredBlocks() }
        }
        assertEquals(1, countBlocks("198.51.100.102"))

        requestBlockCleanup.deleteExpiredBlocks()
        assertEquals(0, countBlocks("198.51.100.102"))
    }

    private fun whileLocked(table: String, lockMillis: Long, action: () -> Unit) {
        val locked = CountDownLatch(1)
        val lock = CompletableFuture.runAsync {
            transactionTemplate.executeWithoutResult {
                jdbcTemplate.execute("lock table $table in access exclusive mode")
                locked.countDown()
                Thread.sleep(lockMillis)
            }
        }
        check(locked.await(10, TimeUnit.SECONDS))
        action()
        lock.get(20, TimeUnit.SECONDS)
    }

    private fun insertExpiredBlock(ip: String) {
        jdbcTemplate.update(
            """
            insert into request_blocks (target_type, target, action, expires_at)
            values ('IP', ?, 'BLOCK', now() - interval '31 days')
            """,
            ip
        )
    }

    private fun insertExpiredToken(): String {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        val tokenHash = TokenHasher.hash(TokenHasher.newToken())
        jdbcTemplate.update(
            """
            insert into refresh_tokens (user_id, token_hash, expires_at, created_at)
            values (?, ?, now() - interval '1 day', now() - interval '15 days')
            """,
            userId,
            tokenHash
        )
        return tokenHash
    }

    private fun countBlocks(ip: String): Int? =
        jdbcTemplate.queryForObject("select count(*) from request_blocks where target = ?", Int::class.java, ip)

    private fun countTokens(tokenHash: String): Int? =
        jdbcTemplate.queryForObject("select count(*) from refresh_tokens where token_hash = ?", Int::class.java, tokenHash)
}
