package com.neup.server.comment

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface CommentRepository : JpaRepository<Comment, Long> {

    fun countByAuthorIdAndCreatedAtAfter(authorId: Long, createdAt: Instant): Long
}
