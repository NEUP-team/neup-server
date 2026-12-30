package com.neup.server.purge

import com.neup.server.TestcontainersConfiguration
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.WithdrawalService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class PurgeDisabledTest(
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val purgeCleanup: PurgeCleanup,
    @Autowired private val purgeService: PurgeService,
    @Autowired private val withdrawalService: WithdrawalService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val userService: UserService
) {

    @Test
    fun `켜지 않으면 기한이 지나도 아무것도 지우지 않고 로그인하면 되돌린다`() {
        val providerUserId = UUID.randomUUID().toString()
        val userId = userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id
        val insertedId = jdbcTemplate.queryForObject(
            """
            insert into posts (author_id, subject_name, category, reason, created_at, deleted_at)
            values (?, '뜨개질', 'HOBBY', '이유', now(), now() - interval '90 days') returning id
            """,
            Long::class.java,
            userId
        )
        val postId = assertNotNull(insertedId)
        withdrawalService.withdraw(userId)
        jdbcTemplate.update("update users set withdrawn_at = now() - interval '90 days' where id = ?", userId)

        purgeCleanup.purgeExpired()

        assertFalse(purgeService.purgeUserIfExpired(userId))
        assertFalse(purgeService.purgePostIfExpired(postId))
        assertEquals(1, jdbcTemplate.queryForObject("select count(*) from posts where id = ?", Int::class.java, postId))
        assertEquals(userId, userService.findOrCreate(AuthProvider.KAKAO, providerUserId).id)
        assertTrue(userRepository.existsByIdAndWithdrawnAtIsNull(userId))
    }
}
