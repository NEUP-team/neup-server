package com.neup.server.moderation

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface BannedWordRepository : Repository<BannedWord, Long> {

    @Query("select w from BannedWord w where w.isEnabled = true order by w.id")
    fun findEnabled(limit: Limit): List<BannedWord>
}
