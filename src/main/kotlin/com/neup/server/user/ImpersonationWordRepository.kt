package com.neup.server.user

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface ImpersonationWordRepository : Repository<ImpersonationWord, Long> {

    @Query("select w from ImpersonationWord w where w.isEnabled = true order by w.id")
    fun findEnabled(limit: Limit): List<ImpersonationWord>
}
