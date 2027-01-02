package com.neup.server.report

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
@Table(name = "reports")
class Report(
    @Column(updatable = false)
    val reporterId: Long?,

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
    @Column(nullable = false, updatable = false)
    val reason: ReportReason,

    @Column(updatable = false)
    val detail: String?,

    @Column(nullable = false, updatable = false)
    val contentSnapshot: String,

    @Column(nullable = false, updatable = false)
    val isCounted: Boolean,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    // 운영자가 확인 목록에서 정하면 DB 트리거가 바꿉니다.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, insertable = false, updatable = false)
    val status: ReportStatus = ReportStatus.WAITING

    @Column(insertable = false, updatable = false)
    val decidedAt: Instant? = null
}
