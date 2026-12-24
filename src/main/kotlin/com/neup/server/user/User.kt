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

    @Column(nullable = false)
    var lastSeenReactionId: Long = 0
        protected set

    fun changeNickname(newNickname: String) {
        nickname = newNickname
        hasTemporaryNickname = false
    }
}
