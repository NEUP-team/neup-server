package com.neup.server.bookmark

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
class BookmarkServiceTest(
    @Autowired private val bookmarkService: BookmarkService,
    @Autowired private val bookmarkRepository: BookmarkRepository,
    @Autowired private val userService: UserService,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val postRepository: PostRepository
) {

    @Test
    fun `같은 사람이 동시에 여러 번 담아도 한 줄만 남는다`() {
        val postId = newPostId()
        val readerId = newUserId()
        val executor = Executors.newFixedThreadPool(8)
        val tasks = List(8) { Callable { bookmarkService.add(readerId, postId) } }

        executor.invokeAll(tasks).forEach { it.get() }
        executor.shutdown()

        val bookmarkCount = bookmarkRepository.findAll().count { it.userId == readerId }
        assertEquals(1, bookmarkCount)
    }

    @Test
    fun `글이 지워지면 담아 둔 것도 함께 지워진다`() {
        val postId = newPostId()
        val readerId = newUserId()
        bookmarkService.add(readerId, postId)

        postRepository.deleteById(postId)

        assertEquals(false, bookmarkRepository.existsByPostIdAndUserId(postId, readerId))
    }

    private fun newUserId(): Long = userService.findOrCreate(AuthProvider.GOOGLE, UUID.randomUUID().toString()).id

    private fun newPostId(): Long {
        val authorId = newUserId()
        val nickname = "b" + UUID.randomUUID().toString().replace("-", "").take(10)
        userService.changeNickname(authorId, nickname)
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
