package com.neup.server.comment

import com.neup.server.user.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "post_comments")
class Comment(
    @Column(nullable = false, updatable = false)
    val postId: Long,

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    val author: User,

    @Column(nullable = false, updatable = false)
    val content: String,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    // hidden_contents의 상태가 바뀔 때 DB 트리거가 채우고 비우므로 코드에서는 읽기만 합니다.
    @Column(insertable = false, updatable = false)
    var hiddenAt: Instant? = null
        protected set
}
