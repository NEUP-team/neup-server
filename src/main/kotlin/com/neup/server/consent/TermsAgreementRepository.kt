package com.neup.server.consent

import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import java.time.Instant

interface TermsAgreementRepository : Repository<TermsAgreement, TermsAgreementId> {

    @Query("select t.agreedAt from TermsAgreement t where t.id.userId = :userId and t.id.termsVersion = :termsVersion")
    fun findAgreedAt(userId: Long, termsVersion: Int): Instant?

    // 다시 동의해도 처음 동의한 시각을 바꾸지 않습니다.
    @Modifying
    @Query(
        value = """
        insert into user_terms_agreements (user_id, terms_version, agreed_at)
        values (:userId, :termsVersion, :agreedAt)
        on conflict do nothing
        """,
        nativeQuery = true
    )
    fun insertIfAbsent(userId: Long, termsVersion: Int, agreedAt: Instant): Int
}
