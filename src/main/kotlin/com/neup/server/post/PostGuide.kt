package com.neup.server.post

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated

@Embeddable
class PostGuide(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val kind: PostGuideKind,

    @Column(nullable = false)
    val title: String,

    @Column(nullable = false)
    val url: String
)
