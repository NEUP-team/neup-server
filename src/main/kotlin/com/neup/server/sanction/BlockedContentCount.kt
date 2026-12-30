package com.neup.server.sanction

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import java.time.Instant

// 글이나 댓글이 막힐 때 moderation이 세어 채우므로 여기서는 읽기만 합니다.
@Entity
@Immutable
@Table(name = "blocked_content_counts")
class BlockedContentCount(
    @Id
    val userId: Long,

    @Column
    val writeSuspendedUntil: Instant?
)
