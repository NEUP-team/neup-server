package com.neup.server.comment

import com.neup.server.TestcontainersConfiguration
import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.moderation.CheckedContent
import com.neup.server.post.Post
import com.neup.server.post.PostCategory
import com.neup.server.post.PostRepository
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.repository.findByIdOrNull
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class CommentServiceTest(
    @Autowired private val commentService: CommentService,
    @Autowired private val commentRepository: CommentRepository,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val postRepository: PostRepository
) {

    @Test
    fun `여러 사람이 동시에 쓰면 쓴 수만큼 댓글 수를 센다`() {
        val postId = newPostId()
        val readerIds = List(20) { newUserIdWithNickname() }
        val executor = Executors.newFixedThreadPool(8)
        val tasks = readerIds.map { readerId ->
            Callable { commentService.create(readerId, postId, CreateCommentRequest("댓글"), CheckedContent.CLEAN) }
        }

        executor.invokeAll(tasks).forEach { it.get() }
        executor.shutdown()

        assertEquals(20, commentCount(postId))
    }

    @Test
    fun `한 사람이 1시간에 61번째로 쓰면 429로 막고 댓글 수는 그대로다`() {
        val postId = newPostId()
        val readerId = newUserIdWithNickname()
        val reader = userRepository.findByIdOrNull(readerId) ?: error("사용자를 만들지 못함")
        val comments = List(60) { Comment(postId, reader, "댓글", Instant.now()) }
        commentRepository.saveAll(comments)

        val exception = assertFailsWith<ApiException> {
            commentService.create(readerId, postId, CreateCommentRequest("댓글"), CheckedContent.CLEAN)
        }

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, exception.errorCode)
        assertEquals(0, commentCount(postId))
    }

    @Test
    fun `1시간이 지난 댓글은 한도에 세지 않는다`() {
        val postId = newPostId()
        val readerId = newUserIdWithNickname()
        val reader = userRepository.findByIdOrNull(readerId) ?: error("사용자를 만들지 못함")
        val oldCreatedAt = Instant.now().minusSeconds(3601)
        val comments = List(60) { Comment(postId, reader, "댓글", oldCreatedAt) }
        commentRepository.saveAll(comments)

        commentService.create(readerId, postId, CreateCommentRequest("댓글"), CheckedContent.CLEAN)

        assertEquals(1, commentCount(postId))
    }

    @Test
    fun `같은 댓글을 동시에 여러 번 지워도 댓글 수는 한 번만 뺀다`() {
        val postId = newPostId()
        val readerId = newUserIdWithNickname()
        val keptComment = commentService.create(readerId, postId, CreateCommentRequest("남길 댓글"), CheckedContent.CLEAN)
        val deletedComment = commentService.create(readerId, postId, CreateCommentRequest("지울 댓글"), CheckedContent.CLEAN)
        val executor = Executors.newFixedThreadPool(4)
        val tasks = List(4) {
            Callable { runCatching { commentService.delete(readerId, postId, deletedComment.id) } }
        }

        val results = executor.invokeAll(tasks).map { it.get() }
        executor.shutdown()

        assertEquals(1, results.count { it.isSuccess })
        assertEquals(1, commentCount(postId))
        assertEquals(listOf(keptComment.id), commentRepository.findAll().filter { it.postId == postId }.map { it.id })
    }

    @Test
    fun `댓글 쓴 사람과 글쓴이가 같은 댓글을 동시에 지워도 댓글 수는 한 번만 뺀다`() {
        val postId = newPostId()
        val postAuthorId = postRepository.findAuthorIdById(postId) ?: error("글이 없음")
        val executor = Executors.newFixedThreadPool(2)

        repeat(5) {
            val commenterId = newUserIdWithNickname()
            val comment = commentService.create(commenterId, postId, CreateCommentRequest("댓글"), CheckedContent.CLEAN)
            val tasks = listOf(commenterId, postAuthorId).map { userId ->
                Callable { runCatching { commentService.delete(userId, postId, comment.id) } }
            }
            val results = executor.invokeAll(tasks).map { it.get() }

            assertEquals(1, results.count { it.isSuccess })
            assertEquals(
                listOf(ErrorCode.COMMENT_NOT_FOUND),
                results.mapNotNull { it.exceptionOrNull() }.map { (it as? ApiException)?.errorCode }
            )
            assertEquals(0, commentCount(postId))
        }
        executor.shutdown()
    }

    @Test
    fun `댓글이 달리는 동안 글쓴이가 다른 댓글을 지워도 서로 막지 않고 수가 맞는다`() {
        val postId = newPostId()
        val postAuthorId = postRepository.findAuthorIdById(postId) ?: error("글이 없음")
        val executor = Executors.newFixedThreadPool(4)

        repeat(8) {
            val oldComment =
                commentService.create(newUserIdWithNickname(), postId, CreateCommentRequest("댓글"), CheckedContent.CLEAN)
            val writerIds = List(3) { newUserIdWithNickname() }
            val writes = writerIds.map { writerId ->
                Callable<Any> {
                    commentService.create(writerId, postId, CreateCommentRequest("새 댓글"), CheckedContent.CLEAN)
                }
            }
            val delete = Callable<Any> { commentService.delete(postAuthorId, postId, oldComment.id) }
            executor.invokeAll(writes + delete).forEach { it.get() }
        }
        executor.shutdown()

        assertEquals(24, commentCount(postId))
    }

    private fun commentCount(postId: Long): Int =
        postRepository.findByIdOrNull(postId)?.commentCount ?: error("글이 없음")

    private fun newUserIdWithNickname(): Long {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        val nickname = "c" + UUID.randomUUID().toString().replace("-", "").take(10)
        userService.changeNickname(userId, nickname)
        return userId
    }

    private fun newPostId(): Long {
        val authorId = newUserIdWithNickname()
        val author = userRepository.findByIdOrNull(authorId) ?: error("작성자를 만들지 못함")
        val post = Post(
            author = author,
            subjectName = "뜨개질",
            category = PostCategory.HOBBY,
            reason = "빠진 이유",
            nextStep = null,
            guides = emptyList(),
            hooks = emptySet(),
            createdAt = Instant.now()
        )
        return postRepository.save(post).id
    }
}
