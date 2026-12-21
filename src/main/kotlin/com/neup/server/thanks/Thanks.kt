package com.neup.server.thanks

import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "post_thanks")
class Thanks(
    @EmbeddedId
    val id: ThanksId,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant
)
