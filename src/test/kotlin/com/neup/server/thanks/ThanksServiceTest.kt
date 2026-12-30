package com.neup.server.thanks

import com.neup.server.TestcontainersConfiguration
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

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class ThanksServiceTest(
    @Autowired private val thanksService: ThanksService,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val postRepository: PostRepository
) {

    @Test
    fun `여러 사람이 동시에 보내면 보낸 사람 수만큼 센다`() {
        val postId = newPostId()
        val readerIds = List(20) { newUserIdWithNickname() }
        val executor = Executors.newFixedThreadPool(8)
        val tasks = readerIds.map { readerId -> Callable { thanksService.send(readerId, postId) } }

        executor.invokeAll(tasks).forEach { it.get() }
        executor.shutdown()

        assertEquals(20, postRepository.findThanksCountById(postId))
    }

    @Test
    fun `같은 사람이 동시에 여러 번 보내도 한 번만 센다`() {
        val postId = newPostId()
        val readerId = newUserIdWithNickname()
        val executor = Executors.newFixedThreadPool(8)
        val tasks = List(8) { Callable { thanksService.send(readerId, postId) } }

        executor.invokeAll(tasks).forEach { it.get() }
        executor.shutdown()

        assertEquals(1, postRepository.findThanksCountById(postId))
    }

    @Test
    fun `같은 사람이 동시에 여러 번 취소해도 한 번만 뺀다`() {
        val postId = newPostId()
        val firstReaderId = newUserIdWithNickname()
        val secondReaderId = newUserIdWithNickname()
        thanksService.send(firstReaderId, postId)
        thanksService.send(secondReaderId, postId)
        val executor = Executors.newFixedThreadPool(8)
        val tasks = List(8) { Callable { thanksService.cancel(firstReaderId, postId) } }

        executor.invokeAll(tasks).forEach { it.get() }
        executor.shutdown()

        assertEquals(1, postRepository.findThanksCountById(postId))
    }

    private fun newUserIdWithNickname(): Long {
        val userId = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id
        val nickname = "t" + UUID.randomUUID().toString().replace("-", "").take(10)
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
