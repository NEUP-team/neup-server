package com.neup.server.sanction

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import java.time.Instant

// 위반(user_violations)이 바뀔 때 DB 트리거가 계산해 채우므로 코드에서는 읽기만 합니다.
@Entity
@Immutable
@Table(name = "user_sanctions")
class UserSanction(
    @Id
    val userId: Long,

    @Column
    val writeSuspendedUntil: Instant?,

    @Column
    val bannedAt: Instant?,

    @Enumerated(EnumType.STRING)
    @Column
    val violatedRule: ViolatedRule?
)
