package com.neup.server.common.ratelimit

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
@Table(name = "request_blocks")
class RequestBlock(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    val targetType: BlockTargetType,

    @Column(nullable = false, updatable = false)
    val target: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val action: RequestBlockAction,

    @Column(nullable = false)
    val createdAt: Instant,

    @Column
    val expiresAt: Instant?
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0
}

enum class RequestBlockAction {
    BLOCK,
    ALLOW
}
