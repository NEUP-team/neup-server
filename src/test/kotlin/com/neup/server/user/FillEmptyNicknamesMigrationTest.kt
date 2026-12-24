package com.neup.server.user

import com.neup.server.TestcontainersConfiguration
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class FillEmptyNicknamesMigrationTest(@Autowired private val jdbcTemplate: JdbcTemplate) {

    @Test
    fun `닉네임이 빈 계정만 규칙에 맞는 서로 다른 닉네임으로 채운다`() {
        migrateTo("15")
        jdbcTemplate.update(
            """
            insert into $SCHEMA.users (provider, provider_user_id, nickname, created_at)
            select 'GOOGLE', 'user-' || n, case when n = 1 then '늪지기' end, now() from generate_series(1, 301) n
            """
        )

        migrateTo("16")

        val rows = jdbcTemplate.queryForList(
            "select provider_user_id, nickname, has_temporary_nickname from $SCHEMA.users"
        )
        val (chosen, filled) = rows.partition { it["provider_user_id"] == "user-1" }
        assertEquals("늪지기", chosen.single()["nickname"])
        assertEquals(false, chosen.single()["has_temporary_nickname"])
        assertEquals(300, filled.map { it["nickname"] }.toSet().size)
        assertTrue(filled.all { it["has_temporary_nickname"] == true })
        assertTrue(filled.all { NICKNAME_RULE.matches(it["nickname"].toString()) })
    }

    private fun migrateTo(version: String) {
        Flyway.configure()
            .dataSource(assertNotNull(jdbcTemplate.dataSource))
            .schemas(SCHEMA)
            .target(version)
            .load()
            .migrate()
    }

    companion object {
        private const val SCHEMA = "fill_empty_nicknames"
        private val NICKNAME_RULE = Regex("^[가-힣0-9]{2,12}$")
    }
}
