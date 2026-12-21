package com.neup.server.post

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface PostRepository : JpaRepository<Post, Long> {

    fun countByAuthorIdAndCreatedAtAfter(authorId: Long, createdAt: Instant): Long
}
