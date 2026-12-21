package com.neup.server.bookmark

import com.jayway.jsonpath.JsonPath
import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.post.Post
import com.neup.server.post.PostCategory
import com.neup.server.post.PostRepository
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class GetMyBookmarksTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val bookmarkRepository: BookmarkRepository,
    @Autowired private val postRepository: PostRepository,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val clock: Clock,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)

    @Test
    fun `내가 담은 글만 담은 최신순으로 주고 nextCursor로 다음 페이지를 이어 준다`() {
        val myId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val firstPostId = createPostId(authorId)
        val secondPostId = createPostId(authorId)
        val thirdPostId = createPostId(authorId)
        addBookmark(secondPostId, myId)
        addBookmark(thirdPostId, myId)
        addBookmark(firstPostId, myId)
        addBookmark(secondPostId, users.newAuthorId())

        val firstPage = getMyPage(myId, "size=2")
        assertEquals(listOf(firstPostId, thirdPostId), ids(firstPage))
        val nextCursor = JsonPath.read<String>(firstPage, "$.nextCursor")
        val lastPage = getMyPage(myId, "cursor=$nextCursor&size=2")
        assertEquals(listOf(secondPostId), ids(lastPage))
        assertNull(JsonPath.read<String?>(lastPage, "$.nextCursor"))
    }

    @Test
    fun `다시 담아도 순서는 그대로고 풀었다가 담으면 맨 위로 온다`() {
        val myId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val firstPostId = createPostId(authorId)
        val secondPostId = createPostId(authorId)
        addBookmark(firstPostId, myId)
        addBookmark(secondPostId, myId)

        addBookmark(firstPostId, myId)
        assertEquals(listOf(secondPostId, firstPostId), ids(getMyPage(myId, "")))

        mockMvc.delete("/api/v1/posts/$firstPostId/bookmarks") { users.bearer(this, myId) }.andExpect { status { isOk() } }
        addBookmark(firstPostId, myId)
        assertEquals(listOf(firstPostId, secondPostId), ids(getMyPage(myId, "")))
    }

    @Test
    fun `항목은 구경하기 목록과 같은 형태이고 소개한 사람이 들어 있다`() {
        val myId = users.newAuthorId()
        val authorId = users.newAuthorId()
        val postId = createPostId(authorId)
        addBookmark(postId, myId)

        mockMvc.get("/api/v1/users/me/bookmarks") { users.bearer(this, myId) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(postId) }
            jsonPath("$.items[0].author.id") { value(authorId) }
            jsonPath("$.items[0].author.nickname") { isString() }
            jsonPath("$.items[0].subjectName") { value("뜨개질") }
            jsonPath("$.items[0].category") { value("HOBBY") }
            jsonPath("$.items[0].starters") { doesNotExist() }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `담은 글이 없으면 빈 목록을 준다`() {
        mockMvc.get("/api/v1/users/me/bookmarks") { users.bearer(this, users.newUserId()) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(0) }
            jsonPath("$.nextCursor") { value(null) }
        }
    }

    @Test
    fun `글이 지워지면 목록에서도 사라진다`() {
        val myId = users.newAuthorId()
        val postId = createPostId(users.newAuthorId())
        addBookmark(postId, myId)

        postRepository.deleteById(postId)

        assertEquals(emptyList(), ids(getMyPage(myId, "")))
    }

    @Test
    fun `size를 빼면 20개까지 준다`() {
        val myId = users.newAuthorId()
        val authorId = users.newAuthorId()
        // 글쓰기와 담기 API는 반복 제한이 있어 저장소로 직접 넣습니다.
        val author = userRepository.findByIdOrNull(authorId) ?: error("사용자가 없습니다.")
        repeat(21) {
            val post = Post(
                author = author,
                subjectName = "뜨개질",
                category = PostCategory.HOBBY,
                reason = "빠진 이유",
                nextStep = null,
                starters = emptyList(),
                hooks = emptySet(),
                createdAt = clock.instant()
            )
            val savedPost = postRepository.save(post)
            bookmarkRepository.save(Bookmark(savedPost, myId, clock.instant()))
        }

        val page = getMyPage(myId, "")
        assertEquals(20, ids(page).size)
    }

    @Test
    fun `잘못된 쿼리는 400으로 응답한다`() {
        val myId = users.newAuthorId()
        val invalidQueries = listOf("size=0", "size=51", "size=abc", "cursor=abc", "cursor=0", "cursor=-1")
        invalidQueries.forEach { query ->
            mockMvc.get("/api/v1/users/me/bookmarks?$query") { users.bearer(this, myId) }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_REQUEST") }
            }
        }
    }

    @Test
    fun `로그인 없이 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/bookmarks").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `위조한 토큰으로 보면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/bookmarks") {
            header(HttpHeaders.AUTHORIZATION, "Bearer forged.token.value")
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    @Test
    fun `없는 사용자의 토큰이면 401로 응답한다`() {
        mockMvc.get("/api/v1/users/me/bookmarks") { users.bearer(this, Long.MAX_VALUE) }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }

    private fun addBookmark(postId: Long, userId: Long) {
        mockMvc.post("/api/v1/posts/$postId/bookmarks") { users.bearer(this, userId) }.andExpect { status { isOk() } }
    }

    private fun getMyPage(userId: Long, query: String): String =
        mockMvc.get("/api/v1/users/me/bookmarks?$query") { users.bearer(this, userId) }
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsString

    private fun ids(page: String): List<Long> = JsonPath.read<List<Number>>(page, "$.items[*].id").map { it.toLong() }

    private fun createPostId(authorId: Long): Long {
        val response = users.createPost(authorId, postBody()).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return JsonPath.read<Number>(response, "$.id").toLong()
    }
}
