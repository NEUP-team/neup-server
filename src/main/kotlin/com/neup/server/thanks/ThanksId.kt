package com.neup.server.thanks

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class ThanksId(
    @Column(name = "post_id", nullable = false, updatable = false)
    val postId: Long,

    @Column(name = "user_id", nullable = false, updatable = false)
    val userId: Long
) : Serializable
