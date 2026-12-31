package com.neup.server.moderation

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.moderation.FakeAiServer.Companion.answer
import com.neup.server.moderation.FakeAiServer.Companion.reply
import com.neup.server.moderation.FakeAiServer.Companion.score
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

// 출시할 때의 설정입니다. Google 없이 금칙어와 AI만으로 막고, AI가 멈추면 확인 목록에 남는지 봅니다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class AiOnlyCheckTest(
    @Autowired mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val googleRequests = AtomicInteger()

    @BeforeEach
    fun reset() {
        server.respondGoogle = {
            googleRequests.incrementAndGet()
            it.score(0.9)
        }
        server.requests.clear()
        jdbcTemplate.update("delete from banned_words")
        jdbcTemplate.update("insert into banned_words (action, category, pattern) values ('BLOCK', '시험', '금지어')")
    }

    @Test
    fun `괜찮으면 올리고 나쁘면 막으며 Google에는 보내지 않는다`() {
        val authorId = users.newAuthorId()
        server.respond = { it.answer("ALLOW") }
        users.createPost(authorId).andExpect { status { isCreated() } }
        server.respond = { it.answer("BLOCK") }
        users.createPost(authorId).andExpectNotAllowed()

        assertEquals(2, server.requests.size)
        assertEquals(0, googleRequests.get())
        assertEquals(emptyList(), flags(authorId))
    }

    @Test
    fun `AI가 멈춰도 금칙어는 막고 나머지는 확인 목록에 넣는다`() {
        val authorId = users.newAuthorId()
        server.respond = { it.reply(500, "{}") }

        users.createPost(authorId, postBody(reason = "금지어")).andExpectNotAllowed()
        users.createPost(authorId).andExpect { status { isCreated() } }

        assertEquals(0, googleRequests.get())
        assertEquals(listOf("false AI 검사 못 함"), flags(authorId))
    }

    private fun ResultActionsDsl.andExpectNotAllowed() = andExpect {
        status { isBadRequest() }
        jsonPath("$.code") { value("CONTENT_NOT_ALLOWED") }
    }

    private fun flags(userId: Long): List<String?> = jdbcTemplate.queryForList(
        """
        select f.is_fully_checked || ' ' || f.reasons from flagged_contents f
        join posts p on p.id = f.post_id
        where p.author_id = ?
        """,
        String::class.java,
        userId
    )

    companion object {
        private val server = FakeAiServer()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("neup.content-check.google.enabled") { false }
            registry.add("neup.content-check.google.url") { server.googleUrl }
            registry.add("neup.content-check.google.token-url") { server.tokenUrl }
            registry.add("neup.content-check.ai.enabled") { true }
            registry.add("neup.content-check.ai.block-enabled") { true }
            registry.add("neup.content-check.ai.url") { server.aiUrl }
            registry.add("neup.content-check.ai.identity-token-url") { server.identityTokenUrl }
            registry.add("neup.content-check.ai.token-url") { server.aiTokenUrl }
            registry.add("neup.content-check.ai.organization-id") { "test-organization" }
            registry.add("neup.content-check.ai.federation-rule-id") { "test-rule" }
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.close()
        }
    }
}
