package com.neup.server.consent

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "user_consents")
class UserConsent(
    @Id
    val userId: Long,

    isAnalyticsAgreed: Boolean,

    decidedAt: Instant
) {
    @Column(name = "over_14_confirmed_at", nullable = false, updatable = false)
    val over14ConfirmedAt: Instant = decidedAt

    @Column(name = "is_analytics_agreed", nullable = false)
    var isAnalyticsAgreed: Boolean = isAnalyticsAgreed
        protected set

    @Column
    var analyticsAgreedAt: Instant? = if (isAnalyticsAgreed) decidedAt else null
        protected set

    @Column(nullable = false)
    var analyticsDecidedAt: Instant = decidedAt
        protected set

    fun decideAnalytics(isAgreed: Boolean, decidedAt: Instant) {
        // 같은 값을 다시 보낸 것으로 처음 고른 시각이 바뀌지 않게 합니다.
        if (isAnalyticsAgreed == isAgreed) return
        isAnalyticsAgreed = isAgreed
        analyticsDecidedAt = decidedAt
        if (isAgreed) analyticsAgreedAt = decidedAt
    }
}
