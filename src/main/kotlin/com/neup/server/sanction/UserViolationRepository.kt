package com.neup.server.sanction

import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface UserViolationRepository : Repository<UserViolation, Long> {

    @Query(
        """
        select v from UserViolation v
        where v.userId = :userId
          and v.canceledAt is null
          and v.postId in :postIds
          and (v.commentId is null or v.commentId in :commentIds)
        """
    )
    fun findActive(userId: Long, postIds: Collection<Long>, commentIds: Collection<Long>): List<UserViolation>
}
