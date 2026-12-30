package com.neup.server.user

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "impersonation_words")
class ImpersonationWord(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val kind: ImpersonationWordKind,

    @Column(nullable = false)
    val word: String
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0

    @Column(name = "is_enabled", nullable = false)
    val isEnabled: Boolean = true
}
