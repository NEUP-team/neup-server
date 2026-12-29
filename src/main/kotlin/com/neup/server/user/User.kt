package com.neup.server.user

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "users")
class User(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    val provider: AuthProvider,

    @Column(nullable = false, updatable = false)
    val providerUserId: String,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    @Column
    var nickname: String? = null
        protected set

    @Column(nullable = false)
    var hasTemporaryNickname: Boolean = false
        protected set

    @Column
    var nicknameChangedAt: Instant? = null
        protected set

    @Column(nullable = false)
    var lastSeenReactionId: Long = 0
        protected set

    // 탈퇴와 복구는 같은 요청이 겹쳐도 한 번만 되도록 UserRepository의 조건부 수정으로만 바꾸고, 여기서는 읽기만 합니다.
    @Column(insertable = false, updatable = false)
    var withdrawnAt: Instant? = null
        protected set

    // 처음 정하는 것은 바꾼 것으로 세지 않습니다.
    fun changeNickname(newNickname: String, now: Instant) {
        if (nickname != null && !hasTemporaryNickname) nicknameChangedAt = now
        nickname = newNickname
        hasTemporaryNickname = false
    }
}
