package com.neup.server.auth

import com.neup.server.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request
import org.springframework.web.servlet.mvc.method.RequestMappingInfo
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import kotlin.test.assertEquals

// 새 API를 만들면 여기에 넣어야 빌드가 통과합니다. 로그인이 필요한 API가 실수로 공개되는 것을 막습니다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ApiListTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired @Qualifier("requestMappingHandlerMapping") private val handlerMapping: RequestMappingHandlerMapping
) {

    @Test
    fun `모든 API가 누구나 또는 로그인 필요 목록 중 하나에 있다`() {
        val listed = PUBLIC_APIS + LOGIN_REQUIRED_APIS

        assertEquals(emptySet(), PUBLIC_APIS intersect LOGIN_REQUIRED_APIS, "두 목록에 모두 있는 API")
        assertEquals(emptySet(), findApis() - listed, "ApiListTest의 목록에 없는 API")
        assertEquals(emptySet(), listed - findApis(), "목록에만 있고 실제로는 없는 API")
    }

    @Test
    fun `로그인 필요 목록의 API만 로그인 없이 보내면 막는다`() {
        val blockedApis = findApis().filter { isBlockedWithoutLogin(it) }.toSet()

        assertEquals(emptySet(), LOGIN_REQUIRED_APIS - blockedApis, "로그인이 필요한데 공개된 API")
        assertEquals(emptySet(), blockedApis - LOGIN_REQUIRED_APIS, "공개인데 로그인을 요구하는 API")
    }

    // 메서드를 정하지 않은 API는 어떤 메서드로도 불리므로, 빠뜨리지 않고 목록에 없는 것으로 봅니다.
    private fun findApis(): Set<String> =
        handlerMapping.handlerMethods
            .filterValues { it.beanType.name.startsWith("com.neup.server.") }
            .keys
            .flatMap { info -> info.patternValues.flatMap { path -> methodsOf(info).map { "$it $path" } } }
            .filterNot { "/api/v1/test/" in it }
            .toSet()

    private fun methodsOf(info: RequestMappingInfo): List<String> =
        info.methodsCondition.methods.map { it.name }.ifEmpty { listOf("ANY") }

    // 로그인 확인에서 막힌 것만 UNAUTHORIZED입니다. 토큰 재발급의 401은 코드가 달라 구분됩니다.
    private fun isBlockedWithoutLogin(api: String): Boolean {
        val (method, pattern) = api.split(" ")
        val path = pattern.replace(PATH_VARIABLE, "1")
        val response = mockMvc.request(HttpMethod.valueOf(method), path).andReturn().response
        return response.status == 401 && "\"UNAUTHORIZED\"" in response.contentAsString
    }

    companion object {
        private val PATH_VARIABLE = Regex("\\{[^}]+}")

        val PUBLIC_APIS = setOf(
            "POST /api/v1/auth/refresh",
            "POST /api/v1/auth/logout",
            "GET /api/v1/auth/signup",
            "POST /api/v1/auth/signup",
            "GET /api/v1/posts",
            "GET /api/v1/posts/{postId}",
            "GET /api/v1/posts/{postId}/related-posts",
            "GET /api/v1/posts/{postId}/comments",
            "GET /api/v1/posts/{postId}/comments/{commentId}",
            "GET /api/v1/users/{userId}",
            "GET /api/v1/users/{userId}/posts"
        )

        val LOGIN_REQUIRED_APIS = setOf(
            "POST /api/v1/posts",
            "PUT /api/v1/posts/{postId}",
            "DELETE /api/v1/posts/{postId}",
            "POST /api/v1/posts/{postId}/thanks",
            "DELETE /api/v1/posts/{postId}/thanks",
            "POST /api/v1/posts/{postId}/bookmarks",
            "DELETE /api/v1/posts/{postId}/bookmarks",
            "POST /api/v1/posts/{postId}/reports",
            "POST /api/v1/posts/{postId}/comments",
            "DELETE /api/v1/posts/{postId}/comments/{commentId}",
            "POST /api/v1/posts/{postId}/comments/{commentId}/reports",
            "GET /api/v1/users/me",
            "PATCH /api/v1/users/me",
            "DELETE /api/v1/users/me",
            "GET /api/v1/users/me/stats",
            "GET /api/v1/users/me/sanction",
            "GET /api/v1/users/me/consent",
            "PUT /api/v1/users/me/consent",
            "PUT /api/v1/users/me/consent/analytics",
            "GET /api/v1/users/me/posts",
            "GET /api/v1/users/me/bookmarks",
            "GET /api/v1/users/me/thanks",
            "GET /api/v1/users/me/comments",
            "GET /api/v1/users/me/reports",
            "GET /api/v1/users/me/reactions",
            "GET /api/v1/users/me/reactions/unseen-count",
            "POST /api/v1/users/me/reactions/seen",
            "POST /api/v1/users/me/reactions/{reactionId}/read"
        )
    }
}
