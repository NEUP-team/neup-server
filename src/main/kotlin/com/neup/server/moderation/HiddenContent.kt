package com.neup.server.moderation

import com.neup.server.report.ReportTargetType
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
@Table(name = "hidden_contents")
class HiddenContent(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    val targetType: ReportTargetType,

    @Column(nullable = false, updatable = false)
    val postId: Long,

    @Column(updatable = false)
    val commentId: Long?,

    @Column(updatable = false)
    val targetUserId: Long?,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val status: HiddenContentStatus,

    @Column(nullable = false)
    val reportCount: Int,

    @Column
    val reportReasons: String?,

    @Column
    val contentSnapshot: String?,

    @Column(nullable = false)
    val createdAt: Instant,

    @Column
    val decidedAt: Instant?
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0
}
