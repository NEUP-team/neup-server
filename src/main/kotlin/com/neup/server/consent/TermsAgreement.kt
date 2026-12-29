package com.neup.server.consent

import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "user_terms_agreements")
class TermsAgreement(
    @EmbeddedId
    val id: TermsAgreementId,

    @Column(nullable = false, updatable = false)
    val agreedAt: Instant
)
