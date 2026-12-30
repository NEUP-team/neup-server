package com.neup.server.sanction

import org.springframework.data.repository.Repository

interface BlockedContentCountRepository : Repository<BlockedContentCount, Long> {

    fun findByUserId(userId: Long): BlockedContentCount?
}
