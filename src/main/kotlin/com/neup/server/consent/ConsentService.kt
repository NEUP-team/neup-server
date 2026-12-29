package com.neup.server.consent

import com.neup.server.common.ApiException
import com.neup.server.common.ErrorCode
import com.neup.server.common.ratelimit.RateLimiter
import com.neup.server.user.UserRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
@EnableConfigurationProperties(ConsentProperties::class)
class ConsentService(
    private val termsAgreementRepository: TermsAgreementRepository,
    private val userConsentRepository: UserConsentRepository,
    private val userRepository: UserRepository,
    private val rateLimiter: RateLimiter,
    private val properties: ConsentProperties,
    private val clock: Clock
) {

    @Transactional(readOnly = true)
    fun getMine(userId: Long): ConsentResponse {
        if (!userRepository.existsByIdAndWithdrawnAtIsNull(userId)) throw ApiException(ErrorCode.UNAUTHORIZED)
        return createResponse(userId)
    }

    // 거절하지 않으면 null입니다. 약관 판을 올리면 새 판에 동의할 때까지 다시 거절합니다.
    // 요청마다 부르므로, 꺼져 있을 때 DB 연결을 잡지 않게 @Transactional을 붙이지 않습니다.
    fun findRejection(userId: Long): ErrorCode? {
        if (!properties.enforced) return null
        if (termsAgreementRepository.findAgreedAt(userId, properties.termsVersion) != null) return null
        // 탈퇴했거나 지워진 계정에 동의하라고 하지 않고, 로그인부터 다시 하게 합니다.
        val isActive = userRepository.existsByIdAndWithdrawnAtIsNull(userId)
        return if (isActive) ErrorCode.CONSENT_REQUIRED else ErrorCode.UNAUTHORIZED
    }

    @Transactional
    fun agree(userId: Long, request: ConsentRequest): ConsentResponse {
        checkRateLimit(userId)
        lockUser(userId)
        // 화면이 예전 약관을 보여 준 채로 지금 약관에 동의한 것으로 남지 않게 합니다.
        if (request.termsVersion != properties.termsVersion) throw ApiException(ErrorCode.TERMS_VERSION_MISMATCH)
        val now = clock.instant()
        termsAgreementRepository.insertIfAbsent(userId, request.termsVersion, now)
        val consent = userConsentRepository.findByUserId(userId)
        if (consent == null) {
            userConsentRepository.save(UserConsent(userId, request.isAnalyticsAgreed, now))
        } else {
            consent.decideAnalytics(request.isAnalyticsAgreed, now)
        }
        return createResponse(userId)
    }

    @Transactional
    fun changeAnalytics(userId: Long, isAgreed: Boolean): ConsentResponse {
        checkRateLimit(userId)
        lockUser(userId)
        val consent = userConsentRepository.findByUserId(userId)
        // 만 14세 이상인지 확인하지 않은 사람의 이용 기록 동의는 받지 않습니다. 끄는 것은 언제나 받습니다.
        if (consent == null && isAgreed) throw ApiException(ErrorCode.CONSENT_REQUIRED)
        consent?.decideAnalytics(isAgreed, clock.instant())
        return createResponse(userId)
    }

    private fun createResponse(userId: Long): ConsentResponse {
        val termsAgreedAt = termsAgreementRepository.findAgreedAt(userId, properties.termsVersion)
        return ConsentResponse(
            termsVersion = properties.termsVersion,
            isRequired = termsAgreedAt == null,
            termsAgreedAt = termsAgreedAt,
            isAnalyticsAgreed = userConsentRepository.findByUserId(userId)?.isAnalyticsAgreed ?: false
        )
    }

    private fun checkRateLimit(userId: Long) {
        if (!rateLimiter.tryAcquire("CONSENT:$userId", properties.maxChangesPerMinute)) {
            throw ApiException(ErrorCode.TOO_MANY_REQUESTS)
        }
    }

    // 여러 탭에서 동시에 보내도 한 번씩 처리하고, 탈퇴한 계정은 로그인부터 다시 하게 합니다.
    private fun lockUser(userId: Long) {
        userRepository.findActiveByIdForUpdate(userId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
    }
}
