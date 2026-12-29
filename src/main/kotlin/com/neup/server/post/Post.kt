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

    subjectName: String,

    category: PostCategory,

    reason: String,

    nextStep: String?,

    guides: List<PostGuide>,

    hooks: Set<PostHook>,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    @Column(nullable = false)
    var subjectName: String = subjectName
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var category: PostCategory = category
        protected set

    @Column(nullable = false)
    var reason: String = reason
        protected set

    @Column
    var nextStep: String? = nextStep
        protected set

    @ElementCollection
    @CollectionTable(name = "post_guides", joinColumns = [JoinColumn(name = "post_id")])
    @OrderColumn(name = "position")
    val guides: MutableList<PostGuide> = guides.toMutableList()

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

    @Column
    var editedAt: Instant? = null
        protected set

    @Column
    var deletedAt: Instant? = null
        protected set

    // hidden_contents의 상태가 바뀔 때 DB 트리거가 채우고 비우므로 코드에서는 읽기만 합니다.
    @Column(insertable = false, updatable = false)
    var hiddenAt: Instant? = null
        protected set

    fun edit(
        subjectName: String,
        category: PostCategory,
        reason: String,
        nextStep: String?,
        guides: List<PostGuide>,
        hooks: Set<PostHook>,
        editedAt: Instant
    ) {
        this.subjectName = subjectName
        this.category = category
        this.reason = reason
        this.nextStep = nextStep
        this.guides.clear()
        this.guides.addAll(guides)
        this.hooks.clear()
        this.hooks.addAll(hooks)
        this.editedAt = editedAt
    }

    fun delete(deletedAt: Instant) {
        this.deletedAt = deletedAt
    }
}
