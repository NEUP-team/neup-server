package com.neup.server.common.ratelimit

import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import kotlin.test.assertEquals

class RequestCategoryTest {

    @Test
    fun `검색어가 있는 읽기 요청은 쿼리를 다르게 적어도 검색으로 센다`() {
        listOf("keyword=a", "keyword", "page=1&keyword=", "%6Beyword=a", "keyword=%zz", "%zz=1&keyword=a").forEach { query ->
            assertEquals(RequestCategory.SEARCH, categoryOf("GET", query), query)
            assertEquals(RequestCategory.SEARCH, categoryOf("HEAD", query), query)
        }
    }

    @Test
    fun `검색어가 없거나 쿼리를 읽을 수 없는 요청은 원래 종류로 센다`() {
        listOf(null, "", "page=1", "keywords=a", "x=keyword", "%zz=1").forEach { query ->
            assertEquals(RequestCategory.READ, categoryOf("GET", query), query)
        }
        assertEquals(RequestCategory.WRITE, categoryOf("POST", "keyword=a"))
        assertEquals(RequestCategory.AUTH, categoryOf("GET", "keyword=a", "/api/v1/auth/refresh"))
    }

    private fun categoryOf(method: String, query: String?, path: String = "/api/v1/posts"): RequestCategory {
        val request = MockHttpServletRequest(method, path)
        request.queryString = query
        return RequestCategory.of(request)
    }
}
