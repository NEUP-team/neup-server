package com.neup.server.reaction

import com.neup.server.TestcontainersConfiguration
import com.neup.server.post.Post
import com.neup.server.post.PostCategory
import com.neup.server.post.PostRepository
import com.neup.server.thanks.ThanksService
import com.neup.server.user.AuthProvider
import com.neup.server.user.UserRepository
import com.neup.server.user.UserService
import com.neup.server.user.findOrCreate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.repository.findByIdOrNull
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class ReactionServiceTest(
    @Autowired private val reactionService: ReactionService,
    @Autowired private val thanksService: ThanksService,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val postRepository: PostRepository,
    @Autowired private val transactionTemplate: TransactionTemplate
) {

    @Test
    fun `안 본 수는 99까지만 센다`() {
        val authorId = newUserIdWithNickname()
        val postId = newPostId(authorId)
        repeat(100) { thanksService.send(newUserIdWithNickname(), postId) }

        assertEquals(99, reactionService.getUnseenCount(authorId).count)
    }

    @Test
    fun `같은 사람이 동시에 여러 번 보내도 새 소식은 하나다`() {
        val authorId = newUserIdWithNickname()
        val postId = newPostId(authorId)
        val readerId = newUserIdWithNickname()
        val executor = Executors.newFixedThreadPool(8)
        val tasks = List(8) { Callable { thanksService.send(readerId, postId) } }

        executor.invokeAll(tasks).forEach { it.get() }
        executor.shutdown()

        assertEquals(1, reactionService.getPage(authorId, null, 50).items.size)
        assertEquals(1, reactionService.getUnseenCount(authorId).count)
    }

    @Test
    fun `봤음 처리는 앞의 값으로 되돌아가지 않는다`() {
        val authorId = newUserIdWithNickname()
        val postId = newPostId(authorId)
        thanksService.send(newUserIdWithNickname(), postId)
        reactionService.markSeen(authorId)
        val seenId = userRepository.findLastSeenReactionIdById(authorId) ?: error("사용자 없음")

        val lowerId = seenId - 1
        transactionTemplate.executeWithoutResult { userRepository.raiseLastSeenReactionId(authorId, lowerId) }

        assertEquals(seenId, userRepository.findLastSeenReactionIdById(authorId))
    }

    private fun newUserIdWithNickname(): Long {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        val nickname = "r" + UUID.randomUUID().toString().replace("-", "").take(10)
        userService.changeNickname(userId, nickname)
        return userId
    }

    private fun newPostId(authorId: Long): Long {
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
