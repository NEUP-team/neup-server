package com.neup.server.sanction

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import java.time.Instant

// 운영자가 글이나 댓글을 내릴 때 DB 트리거가 쌓으므로 코드에서는 읽기만 합니다.
@Entity
@Immutable
@Table(name = "user_violations")
class UserViolation(
    @Id
    val id: Long,

    @Column(nullable = false)
    val userId: Long,

    @Column(nullable = false)
    val postId: Long,

    @Column
    val commentId: Long?,

    @Enumerated(EnumType.STRING)
    @Column
    val violatedRule: ViolatedRule?,

    @Column
    val canceledAt: Instant?
)
