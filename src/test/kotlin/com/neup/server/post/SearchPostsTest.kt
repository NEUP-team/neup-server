package com.neup.server.post

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.dao.QueryTimeoutException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import java.text.Normalizer
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class SearchPostsTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val postRepository: PostRepository,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    // 다른 테스트가 남긴 글이 결과에 섞이지 않게 비웁니다.
    @BeforeEach
    fun clearPosts() {
        jdbcTemplate.update("delete from posts")
    }

    @Test
    fun `맞은 단어가 많은 글부터, 그 수가 같으면 이름에 맞은 글부터 준다`() {
        val bothInReasonId = createPostId("뜨개질", reason = "귀여운 인형을 만들어요")
        val oneInNameId = createPostId("인형 모으기")
        val bothInNameId = createPostId("귀여운 토끼 인형")
        val oneInReasonId = createPostId("별 보기", reason = "귀여운 별")
        createPostId("야구", reason = "시원해요")
        val oneInEachId = createPostId("인형 만들기", reason = "귀여운 것이 좋아요")

        assertFound("귀여운 인형", listOf(bothInNameId, oneInEachId, bothInReasonId, oneInNameId, oneInReasonId))
    }

    @Test
    fun `이름에 맞은 단어 수가 같으면 짧은 이름, 그것도 같으면 최신 글이 먼저다`() {
        val oldId = createPostId("아이유")
        val longNameId = createPostId("아이유 콘서트")
        val newId = createPostId("아이유")
        val longReasonNameId = createPostId("노래방에서 노래 부르기", reason = "아이유 노래")
        val shortReasonNameId = createPostId("노래", reason = "아이유 노래")

        assertFound("아이유", listOf(newId, oldId, longNameId, shortReasonNameId, longReasonNameId))
        assertFound("이유", listOf(newId, oldId, longNameId, shortReasonNameId, longReasonNameId))
    }

    @Test
    fun `종류나 포인트의 이름으로도 찾는다`() {
        val idolId = createPostId("별", category = "IDOL")
        val cuteId = createPostId("뜨개질", hooks = "[\"COMFORT\", \"CUTENESS\"]")
        val twistId = createPostId("야구", hooks = "[\"TWIST_CHARM\"]")

        assertFound("아이돌", listOf(idolId))
        assertFound("귀여움", listOf(cuteId))
        listOf("반전 매력", "반전매력", "매력").forEach { keyword -> assertFound(keyword, listOf(twistId)) }
        assertFound("취미", listOf(twistId, cuteId))
        assertFound("굿즈", emptyList())
    }

    @Test
    fun `종류나 포인트에만 맞은 글은 이름이나 빠진 이유에 맞은 글 뒤에 둔다`() {
        val nameId = createPostId("아이돌 콘서트")
        val reasonId = createPostId("야구", reason = "아이돌 시구를 봤어요")
        val oldBothId = createPostId("별", category = "IDOL", hooks = "[\"CUTENESS\"]")
        val oldIdolId = createPostId("달", category = "IDOL")
        val cuteId = createPostId("해", hooks = "[\"CUTENESS\", \"COMFORT\"]")
        val newIdolId = createPostId("비", category = "IDOL")

        assertFound("아이돌", listOf(nameId, reasonId, newIdolId, oldIdolId, oldBothId))
        assertFound("아이돌 귀여움", listOf(nameId, reasonId, oldBothId, newIdolId, cuteId, oldIdolId))
    }

    @Test
    fun `이름이나 빠진 이유에 맞은 글의 순서는 종류나 포인트에 맞아도 바뀌지 않는다`() {
        val oldId = createPostId("아이돌", category = "IDOL", hooks = "[\"CUTENESS\"]")
        val newId = createPostId("아이돌")

        assertFound("아이돌 귀여움", listOf(newId, oldId))
    }

    @Test
    fun `종류나 포인트로 찾아도 고른 필터에 맞는 글만 준다`() {
        createPostId("별", category = "IDOL")
        val comfortId = createPostId("달", category = "IDOL", hooks = "[\"COMFORT\"]")

        assertEquals(listOf(comfortId), ids(search("아이돌", "hook" to "COMFORT")))
        assertEquals(emptyList(), ids(search("아이돌", "category" to "HOBBY")))
    }

    @Test
    fun `한 글자는 이름에서만 찾는다`() {
        val nameId = createPostId("별 보기", reason = "예뻐요")
        createPostId("뜨개질", reason = "별 모양을 떠요")

        assertFound("별", listOf(nameId))
    }

    @Test
    fun `빠진 이유는 띄어쓰기를 넘어 맞추지 않는다`() {
        createPostId("뜨개질", reason = "좋아 이유는 없어요")

        assertFound("아이유", emptyList())
    }

    @Test
    fun `띄어쓰기와 대소문자를 구분하지 않는다`() {
        val koreanId = createPostId("아이 유")
        val englishId = createPostId("New　Jeans")

        listOf("아이유", " 아 이 유 ", "아이　유").forEach { keyword -> assertFound(keyword, listOf(koreanId)) }
        listOf("newjeans", "NEW JEANS", "wj").forEach { keyword -> assertFound(keyword, listOf(englishId)) }
    }

    @Test
    fun `자모를 풀어 쓴 한글도 같은 글자로 찾는다`() {
        val decomposed = Normalizer.normalize("뜨개질", Normalizer.Form.NFD)
        val composedId = createPostId("뜨개질")
        val decomposedId = createPostId(decomposed)

        assertFound("뜨개질", listOf(decomposedId, composedId))
        assertFound(decomposed, listOf(decomposedId, composedId))
    }

    @Test
    fun `합치면 길어지는 글자로 가득 찬 이름도 올릴 수 있다`() {
        createPostId("\u0958".repeat(30))
    }

    @Test
    fun `특수 문자는 보통 글자로 찾는다`() {
        val percentId = createPostId("100% 귤")
        val underscoreId = createPostId("a_b")
        createPostId("뜨개질")

        assertFound("%", listOf(percentId))
        assertFound("_", listOf(underscoreId))
        listOf("\\", "'or/**/1=1--", "a%b", "a?b").forEach { keyword -> assertFound(keyword, emptyList()) }
    }

    @Test
    fun `닉네임에서는 찾지 않는다`() {
        val authorId = users.newAuthorId()
        val nickname = jdbcTemplate.queryForObject("select nickname from users where id = ?", String::class.java, authorId)
        users.createPost(authorId, postBody(subjectName = "뜨개질")).andExpect { status { isCreated() } }

        assertFound(checkNotNull(nickname), emptyList())
    }

    @Test
    fun `종류와 포인트, 페이지를 함께 쓸 수 있다`() {
        val hobbyId = createPostId("별 보기", category = "HOBBY", hooks = "[\"COMFORT\"]")
        val idolId = createPostId("별", category = "IDOL", hooks = "[\"COMFORT\"]")
        createPostId("뜨개질", category = "HOBBY", hooks = "[\"COMFORT\"]")

        assertEquals(listOf(hobbyId), ids(search("별", "category" to "HOBBY", "hook" to "COMFORT")))
        val secondPage = search("별", "page" to "2", "size" to "1")
        assertEquals(listOf(hobbyId), ids(secondPage))
        assertEquals(emptyList(), ids(search("별", "page" to "${Int.MAX_VALUE}", "size" to "50")))
        assertEquals(2, JsonPath.read(secondPage, "$.totalPages"))
        assertEquals(listOf(idolId), ids(search("별", "page" to "1", "size" to "1")))
    }

    @Test
    fun `빠지는 포인트를 여러 개 고르면 모두 있는 글에서만 찾는다`() {
        createPostId("별", hooks = "[\"COMFORT\"]")
        val bothId = createPostId("별", hooks = "[\"COMFORT\", \"CUTENESS\"]")
        createPostId("뜨개질", hooks = "[\"COMFORT\", \"CUTENESS\"]")

        val body = search("별", "hook" to "COMFORT", "hook" to "CUTENESS", "hook" to "COMFORT")
        assertEquals(listOf(bothId), ids(body))
        assertEquals(1, JsonPath.read(body, "$.totalCount"))
    }

    @Test
    fun `두 번째 페이지는 첫 페이지에 나온 글을 건너뛴다`() {
        val oldestId = createPostId("별")
        repeat(2) { createPostId("별") }

        assertEquals(listOf(oldestId), ids(search("별", "page" to "2", "size" to "2")))
    }

    @Test
    fun `지운 글과 숨겨진 글, 탈퇴한 사람의 글은 찾지 않는다`() {
        val keptId = createPostId("별")
        val deletedAuthorId = users.newAuthorId()
        val deletedId = createPostId("별", deletedAuthorId)
        mockMvc.delete("/api/v1/posts/$deletedId") { users.bearer(this, deletedAuthorId) }.andExpect { status { isNoContent() } }
        val hiddenId = createPostId("별")
        jdbcTemplate.update("insert into hidden_contents (target_type, post_id) values ('POST', ?)", hiddenId)
        val withdrawnAuthorId = users.newAuthorId()
        createPostId("별", withdrawnAuthorId)
        mockMvc.delete("/api/v1/users/me") { users.bearer(this, withdrawnAuthorId) }.andExpect { status { isNoContent() } }

        assertFound("별", listOf(keptId))
        assertFound("취미", listOf(keptId))
    }

    @Test
    fun `비었거나 너무 길거나 제어 문자가 있는 검색어는 400으로 응답한다`() {
        listOf("", "   ", "　", "\u00A0", "가".repeat(31), "가\n나", "가\u0000나", "\u202E가").forEach { keyword ->
            mockMvc.get("/api/v1/posts") { param("keyword", keyword) }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
        assertFound("가".repeat(30), emptyList())
    }

    @Test
    fun `검색이 오래 걸리면 끝까지 기다리지 않고 멈춘다`() {
        val words = arrayOf("아이유")
        checkNotNull(jdbcTemplate.dataSource).connection.use { connection ->
            connection.autoCommit = false
            connection.createStatement().use { it.execute("lock table posts in access exclusive mode") }
            try {
                assertTimeoutPreemptively(Duration.ofSeconds(20)) {
                    assertFailsWith<QueryTimeoutException> { postRepository.countSearched(words, words, words, null, emptyArray()) }
                    assertFailsWith<QueryTimeoutException> { postRepository.findSearchedIds(words, words, words, null, emptyArray(), 1, 0) }
                }
            } finally {
                connection.rollback()
            }
        }
    }

    private fun assertFound(keyword: String, ids: List<Long>) {
        val body = search(keyword)
        assertEquals(ids, ids(body), keyword)
        assertEquals(ids.size, JsonPath.read(body, "$.totalCount"), keyword)
    }

    private fun search(keyword: String, vararg params: Pair<String, String>): String =
        mockMvc.get("/api/v1/posts") {
            param("keyword", keyword)
            params.forEach { (name, value) -> param(name, value) }
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun createPostId(
        subjectName: String,
        authorId: Long = users.newAuthorId(),
        category: String = "HOBBY",
        reason: String = "좋아요",
        hooks: String = "[]"
    ): Long {
        val body = postBody(subjectName = subjectName, category = "\"$category\"", reason = reason, hooks = hooks)
        val response = users.createPost(authorId, body).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
