package com.neup.server.user

import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import java.time.Instant

interface BlockedNicknameRepository : Repository<User, Long> {

    @Query(
        value = """
        select exists (
            select 1 from blocked_nicknames where lower(nickname) = lower(:nickname) and not is_allowed
        )
        """,
        nativeQuery = true
    )
    fun isBlocked(nickname: String): Boolean

    // 운영자가 한 번 허용한 닉네임이어도 새로 쓴 사람이 다시 제재받았으면 다시 막습니다.
    @Modifying
    @Query(
        value = """
        insert into blocked_nicknames (nickname, violated_rule, created_at)
        select u.nickname, s.violated_rule, :now
        from users u
        join user_sanctions s on s.user_id = u.id
        where u.id = :userId and u.nickname is not null and s.level > 0
        on conflict (lower(nickname)) do update
        set nickname = excluded.nickname, violated_rule = excluded.violated_rule,
            is_allowed = false, created_at = excluded.created_at
        """,
        nativeQuery = true
    )
    fun blockNicknameIfSanctioned(userId: Long, now: Instant): Int
}
