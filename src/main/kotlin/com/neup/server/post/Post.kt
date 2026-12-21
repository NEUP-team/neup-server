package com.neup.server.post

import com.neup.server.user.User
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.OrderColumn
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "posts")
class Post(
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    val author: User,

    @Column(nullable = false)
    val subjectName: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val category: PostCategory,

    @Column(nullable = false)
    val reason: String,

    @Column
    val nextStep: String?,

    starters: List<PostStarter>,

    hooks: Set<PostHook>,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    @ElementCollection
    @CollectionTable(name = "post_starters", joinColumns = [JoinColumn(name = "post_id")])
    @OrderColumn(name = "position")
    val starters: MutableList<PostStarter> = starters.toMutableList()

    @ElementCollection
    @CollectionTable(name = "post_hooks", joinColumns = [JoinColumn(name = "post_id")])
    @Enumerated(EnumType.STRING)
    @Column(name = "hook", nullable = false)
    val hooks: MutableSet<PostHook> = hooks.toMutableSet()

    @Column(nullable = false)
    var thanksCount: Int = 0
        protected set

    @Column(nullable = false)
    var commentCount: Int = 0
        protected set
}
