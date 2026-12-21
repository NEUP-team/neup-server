package com.neup.server.reaction

import com.neup.server.comment.Comment
import com.neup.server.post.Post
import com.neup.server.user.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "reactions")
class Reaction(
    @Column(nullable = false, updatable = false)
    val recipientId: Long,

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false, updatable = false)
    val actor: User,

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false, updatable = false)
    val post: Post,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    val type: ReactionType,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comment_id", updatable = false)
    val comment: Comment?,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    @Column(nullable = false)
    var canceled: Boolean = false
        protected set

    @Column
    var readAt: Instant? = null
        protected set
}
