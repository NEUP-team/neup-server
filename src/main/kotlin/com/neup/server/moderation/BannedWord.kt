package com.neup.server.moderation

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "banned_words")
class BannedWord(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val action: BannedWordAction,

    @Column(nullable = false)
    val category: String,

    @Column(nullable = false)
    val pattern: String
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    @Column(name = "is_enabled", nullable = false)
    val isEnabled: Boolean = true
}
