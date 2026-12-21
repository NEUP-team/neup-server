package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import kotlin.test.assertEquals
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetPostsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `최신 글부터 size만큼 주고 nextCursor로 다음 페이지를 이어 준다`() {
        val authorId = users.newAuthorId()
        val postIds = List(5) { createPostId(authorId, postBody()) }
        val afterLast = postIds.last() + 1

        val firstPage = getPage("cursor=$afterLast&size=2")
        assertEquals(listOf(postIds[4], postIds[3]), ids(firstPage))
        val secondCursor = JsonPath.read<String>(firstPage, "$.nextCursor")
        val secondPage = getPage("cursor=$secondCursor&size=2")
        assertEquals(listOf(postIds[2], postIds[1]), ids(secondPage))
    }

    @Test
    fun `목록 항목은 카드에 필요한 필드만 담는다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, PostTestUsers.VALID_POST)

        mockMvc.get("/api/v1/posts?cursor=${postId + 1}&size=1").andExpect {
            status { isOk() }
            jsonPath("$.items[0].id") { value(postId) }
            jsonPath("$.items[0].author.id") { value(authorId) }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].category") { value("HOBBY") }
            jsonPath("$.items[0].hooks[0]") { value("HANDMADE_JOY") }
            jsonPath("$.items[0].thanksCount") { value(0) }
            jsonPath("$.items[0].createdAt") { exists() }
            jsonPath("$.items[0].starters") { doesNotExist() }
            jsonPath("$.items[0].isMine") { doesNotExist() }
        }
    }

    @Test
    fun `마지막 페이지면 nextCursor가 null이다`() {
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId, postBody())

        val page = getPage("cursor=${postId + 1}&size=50")
        val lastPage = generateSequence(page) { current ->
            val nextCursor = JsonPath.read<String?>(current, "$.nextCursor") ?: return@generateSequence null
            getPage("cursor=$nextCursor&size=50")
        }.last()
        assertNull(JsonPath.read<String?>(lastPage, "$.nextCursor"))
    }

    @Test
    fun `종류와 빠지는 포인트로 거르면 둘 다 맞는 글만 준다`() {
        val authorId = users.newAuthorId()
        val hobbyComfort = createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = "[\"COMFORT\"]"))
        val hobbyGrowth = createPostId(authorId, postBody(category = "\"HOBBY\"", hooks = "[\"GROWTH_STORY\"]"))
        val idolComfort = createPostId(authorId, postBody(category = "\"IDOL\"", hooks = "[\"COMFORT\",\"CUTENESS\"]"))
        val myPostIds = setOf(hobbyComfort, hobbyGrowth, idolComfort)
        val afterLast = idolComfort + 1

        fun myIds(query: String): List<Long> = ids(getPage("cursor=$afterLast&size=50&$query")).filter { it in myPostIds }

        assertEquals(listOf(hobbyGrowth, hobbyComfort), myIds("category=HOBBY"))
        assertEquals(listOf(idolComfort, hobbyComfort), myIds("hook=COMFORT"))
        assertEquals(listOf(hobbyComfort), myIds("category=HOBBY&hook=COMFORT"))
        assertEquals(emptyList(), myIds("category=GOODS"))
    }

    @Test
    fun `잘못된 쿼리는 400으로 응답한다`() {
        val invalidQueries = listOf("size=0", "size=51", "size=abc", "cursor=abc", "cursor=0", "cursor=-1", "category=LOVE", "category=hobby", "hook=LOVE")
        invalidQueries.forEach { query ->
            mockMvc.get("/api/v1/posts?$query").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `size를 빼면 20개까지 준다`() {
        val authorId = users.newAuthorId()
        val postIds = List(10) { createPostId(authorId, postBody()) } + List(10) { createPostId(users.newAuthorId(), postBody()) } +
            List(1) { createPostId(users.newAuthorId(), postBody()) }

        val page = getPage("cursor=${postIds.last() + 1}")
        assertEquals(20, ids(page).size)
    }

    private fun getPage(query: String): String =
        mockMvc.get("/api/v1/posts?$query").andExpect { status { isOk() } }.andReturn().response.contentAsString

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun createPostId(authorId: Long, body: String): Long {
        val response = users.createPost(authorId, body).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
