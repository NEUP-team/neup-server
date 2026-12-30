package com.neup.server.moderation

import com.neup.server.TestcontainersConfiguration
import com.neup.server.auth.AccessTokenProvider
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.post.PostTestUsers
import com.neup.server.post.PostTestUsers.Companion.guide
import com.neup.server.post.PostTestUsers.Companion.postBody
import com.neup.server.reaction.ReactionTestActions
import com.neup.server.user.UserService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class ContentCheckTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val contentChecker: ContentChecker,
    @Autowired private val contentCheckCleanup: ContentCheckCleanup,
    @Autowired private val properties: ContentCheckProperties,
    @Autowired userService: UserService,
    @Autowired accessTokenProvider: AccessTokenProvider
) {
    private val users = PostTestUsers(mockMvc, userService, accessTokenProvider)
    private val actions = ReactionTestActions(mockMvc, users)

    @BeforeEach
    fun insertBannedWords() {
        jdbcTemplate.update("delete from banned_words")
        jdbcTemplate.update(
            "insert into banned_words (action, category, pattern) values ('BLOCK', '시험', '금지어'), ('REVIEW', '시험', '애매어')"
        )
    }

    @Test
    fun `글의 어느 칸이든 금칙어가 있으면 저장하지 않고 어느 말인지 알리지 않는다`() {
        val authorId = users.newAuthorId()

        listOf(
            postBody(subjectName = "금지어"),
            postBody(reason = "이 금지어 추천"),
            postBody(nextStep = "\"금.지.어 팝니다\""),
            postBody(guides = "[${guide(title = "금 지 어")}]")
        ).forEach { body ->
            users.createPost(authorId, body).andExpectNotAllowed()
        }

        assertEquals(0, count("select count(*) from posts where author_id = ?", authorId))
        assertEquals(4, count("select count(*) from blocked_contents where user_id = ? and target_type = 'POST'", authorId))
    }

    @Test
    fun `댓글과 닉네임도 금칙어를 막고 원래 값을 그대로 둔다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()

        createComment(postId, readerId, "야 이 금지어").andExpectNotAllowed()
        changeNickname(readerId, "금지어_1").andExpectNotAllowed()

        assertEquals(0, count("select comment_count from posts where id = ?", postId))
        assertEquals(0, count("select count(*) from users where id = ? and nickname = '금지어_1'", readerId))
        assertEquals(2, count("select count(*) from blocked_contents where user_id = ?", readerId))
    }

    @Test
    fun `고칠 때도 막고 원래 글은 그대로다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)

        editPost(postId, authorId, postBody(reason = "금지어 쿠폰")).andExpectNotAllowed()

        assertEquals(1, count("select count(*) from posts where id = ? and subject_name = '뜨개질'", postId))
    }

    @Test
    fun `남의 글이나 없는 글은 검사하지 않고 한도도 쓰지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val otherId = users.newAuthorId()

        editPost(postId, otherId, postBody(reason = "금지어")).andExpect { status { isForbidden() } }
        createComment(Long.MAX_VALUE, otherId, "금지어").andExpect { status { isNotFound() } }

        assertEquals(0, usedUnits(otherId))
        assertEquals(0, count("select count(*) from blocked_contents where user_id = ?", otherId))
    }

    @Test
    fun `글자가 그대로인 고치기는 다시 검사하지 않는다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val body = postBody(reason = "가".repeat(200))
        editPost(postId, authorId, body).andExpect { status { isOk() } }
        val usedBefore = usedUnits(authorId)

        val sameTexts = postBody(reason = "가".repeat(200), category = "\"GOODS\"", hooks = "[\"CUTENESS\"]")
        editPost(postId, authorId, sameTexts).andExpect {
            status { isOk() }
            jsonPath("$.category") { value("GOODS") }
        }

        assertEquals(usedBefore, usedUnits(authorId))
    }

    @Test
    fun `애매한 글과 댓글은 올리고 확인 목록에 넣는다`() {
        val authorId = users.newAuthorId()
        users.createPost(authorId, postBody(reason = "드라마 애매어에 빠졌어요")).andExpect { status { isCreated() } }
        val postId = latestPostId(authorId)
        val commentId = actions.createCommentId(postId, authorId, "애매어 좋아요")

        getPost(postId).andExpect { status { isOk() } }
        val sql = "select target_type || ' ' || status || ' ' || reasons from flagged_contents where post_id = ? order by id"
        assertEquals(
            listOf<String?>("POST WAITING 금칙어 시험", "COMMENT WAITING 금칙어 시험"),
            jdbcTemplate.queryForList(sql, String::class.java, postId)
        )
        assertEquals(1, count("select count(*) from flagged_contents where comment_id = ?", commentId))
    }

    @Test
    fun `표에 쓸 금칙어가 없으면 올리되 검사하지 못한 것으로 확인 목록에 넣는다`() {
        jdbcTemplate.update("update banned_words set is_enabled = false")

        val postId = actions.createPostId(users.newAuthorId())

        val sql = "select count(*) from flagged_contents where post_id = ? and not is_fully_checked " +
            "and reasons = '금칙어 검사 못 함'"
        assertEquals(1, count(sql, postId))
    }

    @Test
    fun `괜찮은 글은 확인 목록에 넣지 않는다`() {
        val postId = actions.createPostId(users.newAuthorId())

        assertEquals(0, count("select count(*) from flagged_contents where post_id = ?", postId))
    }

    @Test
    fun `AI와 링크 검사는 켜지 않으면 보내지도 세지도 않는다`() {
        val authorId = users.newAuthorId()

        users.createPost(authorId).andExpect { status { isCreated() } }

        editLinks(authorId)

        assertEquals(0, count("select count(*) from bashing_check_user_usages where user_id = ?", authorId))
        assertEquals(0, count("select count(*) from link_check_user_usages where user_id = ?", authorId))
        assertEquals(0, count("select count(*) from flagged_contents f join posts p on p.id = f.post_id where p.author_id = ?", authorId))
    }

    @Test
    fun `한 사람의 AI 검사 한도가 올릴 수 있는 양보다 작지 않아 검사 없이 올릴 수 없다`() {
        assertTrue(properties.ai.maxChecksPerUserPerDay >= properties.maxUnitsPerUserPerDay)
    }

    @Test
    fun `운영자가 내리면 숨기고 쓴 사람에게 알리며, 다시 두면 되살린다`() {
        val authorId = users.newAuthorId()
        users.createPost(authorId, postBody(reason = "드라마 애매어에 빠졌어요"))
        val postId = latestPostId(authorId)

        decide("post_id = $postId", "REMOVED")

        getPost(postId).andExpect { status { isNotFound() } }
        assertEquals(1, reactionCount(authorId, "POST_HIDDEN"))
        assertEquals(1, count("select count(*) from flagged_contents where post_id = ? and decided_at is not null", postId))

        decide("post_id = $postId", "KEPT")

        getPost(postId).andExpect { status { isOk() } }
        assertEquals(1, reactionCount(authorId, "POST_RESTORED"))
    }

    @Test
    fun `댓글을 내리면 그 댓글만 숨기고 댓글 수를 뺀다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val commentId = actions.createCommentId(postId, readerId, "애매어 좋아요")

        decide("comment_id = $commentId", "REMOVED")

        getPost(postId).andExpect {
            status { isOk() }
            jsonPath("$.commentCount") { value(0) }
        }
        assertEquals(1, reactionCount(readerId, "COMMENT_HIDDEN"))
        assertEquals(1, count("select count(*) from hidden_contents where target_user_id = ?", readerId))
    }

    @Test
    fun `확인한 글을 고쳐 다시 걸리면 다시 확인 전으로 돌아간다`() {
        val authorId = users.newAuthorId()
        users.createPost(authorId, postBody(reason = "드라마 애매어에 빠졌어요"))
        val postId = latestPostId(authorId)
        decide("post_id = $postId", "KEPT")

        editPost(postId, authorId, postBody(reason = "영화 애매어에 빠졌어요")).andExpect { status { isOk() } }

        val sql = "select count(*) from flagged_contents where post_id = ? and status = 'WAITING' " +
            "and decided_at is null and content_snapshot like '%영화%'"
        assertEquals(1, count(sql, postId))
    }

    @Test
    fun `하루 한도를 넘으면 429 DAILY_LIMIT_EXCEEDED로 막고 다음 날 다시 된다`() {
        val authorId = users.newAuthorId()
        val postId = actions.createPostId(authorId)
        val today = "(now() at time zone 'Asia/Seoul')::date"
        jdbcTemplate.update("update content_check_user_usages set units = 99 where user_id = ?", authorId)

        createComment(postId, authorId, "가".repeat(101)).andExpectDailyLimit()
        createComment(postId, authorId, "가".repeat(100)).andExpect { status { isCreated() } }
        createComment(postId, authorId, "가").andExpectDailyLimit()
        users.createPost(authorId).andExpectDailyLimit()
        editPost(postId, authorId, postBody()).andExpectDailyLimit()
        changeNickname(authorId, "늪지기99").andExpectDailyLimit()

        jdbcTemplate.update("update content_check_user_usages set used_on = $today - 1 where user_id = ?", authorId)
        createComment(postId, authorId, "가").andExpect { status { isCreated() } }
    }

    @Test
    fun `동시에 보내도 한 사람의 하루 한도를 넘지 않는다`() {
        val userId = users.newUserId()
        val executor = Executors.newFixedThreadPool(8)
        val input = AiCheckInput(subject = "뜨개질", reason = "따뜻해요")
        val tasks = List(30) {
            Callable { runCatching { contentChecker.check(userId, CheckTarget.POST, listOf("가".repeat(500)), input) } }
        }

        val results = executor.invokeAll(tasks).map { it.get() }
        executor.shutdown()

        assertEquals(20, results.count { it.isSuccess })
        val errorCodes = results.mapNotNull { (it.exceptionOrNull() as? ApiException)?.errorCode }
        assertEquals(List(10) { ErrorCode.DAILY_LIMIT_EXCEEDED }, errorCodes)
        assertEquals(100, usedUnits(userId))
    }

    @Test
    fun `막은 내용은 30일이 지나면 지우고 지난날의 사용량도 지운다`() {
        val userId = users.newUserId()
        insertBlocked(userId, "31 days")
        insertBlocked(userId, "29 days")
        jdbcTemplate.update(
            "insert into content_check_user_usages values (?, (now() at time zone 'Asia/Seoul')::date - 1, 3)",
            userId
        )
        jdbcTemplate.update(
            """
            insert into bashing_check_user_usages
            values (?, (now() at time zone 'Asia/Seoul')::date - 1, 3), (?, (now() at time zone 'Asia/Seoul')::date, 2)
            """,
            userId,
            userId
        )

        jdbcTemplate.update(
            """
            insert into link_check_user_usages
            values (?, (now() at time zone 'Asia/Seoul')::date - 1, 3), (?, (now() at time zone 'Asia/Seoul')::date, 2)
            """,
            userId,
            userId
        )

        contentCheckCleanup.deleteExpired()

        assertEquals(2, count("select sum(links) from link_check_user_usages where user_id = ?", userId))
        assertEquals(1, count("select count(*) from blocked_contents where user_id = ?", userId))
        assertEquals(0, usedUnits(userId))
        assertEquals(2, count("select sum(checks) from bashing_check_user_usages where user_id = ?", userId))
    }

    @Test
    fun `계정이나 댓글을 지우면 막은 내용과 확인 목록도 함께 지워진다`() {
        val postId = actions.createPostId(users.newAuthorId())
        val readerId = users.newAuthorId()
        val commentId = actions.createCommentId(postId, readerId, "애매어 좋아요")
        createComment(postId, readerId, "금지어")

        actions.deleteComment(postId, commentId, readerId).andExpect { status { isNoContent() } }
        assertEquals(0, count("select count(*) from flagged_contents where post_id = ?", postId))

        jdbcTemplate.update("delete from users where id = ?", readerId)
        assertEquals(0, count("select count(*) from blocked_contents where user_id = ?", readerId))
        assertEquals(0, usedUnits(readerId))
    }

    private fun ResultActionsDsl.andExpectNotAllowed() = andExpect {
        status { isBadRequest() }
        content { json("""{"code":"CONTENT_NOT_ALLOWED","message":"올릴 수 없는 내용이 있습니다."}""") }
        jsonPath("$.length()") { value(2) }
    }

    private fun ResultActionsDsl.andExpectDailyLimit() = andExpect {
        status { isTooManyRequests() }
        jsonPath("$.code") { value("DAILY_LIMIT_EXCEEDED") }
    }

    private fun createComment(postId: Long, userId: Long, text: String): ResultActionsDsl =
        mockMvc.post("/api/v1/posts/$postId/comments") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"content":"$text"}"""
        }

    private fun editPost(postId: Long, userId: Long, body: String): ResultActionsDsl =
        mockMvc.put("/api/v1/posts/$postId") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun editLinks(authorId: Long) {
        val body = postBody(guides = "[${guide(url = "https://example.com/a")}]")
        val otherLinkBody = postBody(guides = "[${guide(url = "https://example.com/b")}]")
        editPost(latestPostId(authorId), authorId, body).andExpect { status { isOk() } }
        editPost(latestPostId(authorId), authorId, otherLinkBody).andExpect { status { isOk() } }
    }

    private fun changeNickname(userId: Long, nickname: String): ResultActionsDsl =
        mockMvc.patch("/api/v1/users/me") {
            users.bearer(this, userId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"nickname":"$nickname"}"""
        }

    private fun getPost(postId: Long): ResultActionsDsl = mockMvc.get("/api/v1/posts/$postId")

    private fun decide(condition: String, status: String) {
        jdbcTemplate.update("update flagged_contents set status = ?, violated_rule = 'SPAM' where $condition", status)
    }

    private fun insertBlocked(userId: Long, age: String) {
        jdbcTemplate.update(
            """
            insert into blocked_contents (user_id, target_type, reasons, content, created_at)
            values (?, 'POST', '시험', '시험', now() - ?::interval)
            """,
            userId,
            age
        )
    }

    private fun latestPostId(authorId: Long): Long =
        jdbcTemplate.queryForObject("select max(id) from posts where author_id = ?", Long::class.java, authorId)
            ?: error("글이 없음")

    private fun reactionCount(userId: Long, type: String): Int =
        count("select count(*) from reactions where recipient_id = ? and type = '$type'", userId)

    private fun usedUnits(userId: Long): Int =
        count("select coalesce(sum(units), 0) from content_check_user_usages where user_id = ?", userId)

    private fun count(sql: String, id: Long): Int =
        jdbcTemplate.queryForObject(sql, Int::class.java, id) ?: error("값이 없음")
}
