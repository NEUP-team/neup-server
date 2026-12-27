package com.neup.server.moderation

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import java.time.Clock
import java.time.Instant
import java.util.Locale

@Component
class GoogleTextChecker(
    private val properties: ContentCheckProperties,
    private val clock: Clock
) {

    private val restClient = RestClient.builder().requestFactory(requestFactory()).build()

    @Volatile
    private var accessToken: AccessToken? = null

    // 검사하지 못하면 null을 돌려줍니다. 기다리는 시간과 쓰는 양이 늘지 않게 다시 시도하지 않습니다.
    fun check(content: String): CheckOutcome? =
        try {
            val scores = requestScores(content)
            if (scores == null) log.warn("Google 텍스트 검사 응답에 점수가 없음")
            scores?.let { toOutcome(it) }
        } catch (e: HttpClientErrorException) {
            // 권한이나 설정이 틀리면 저절로 풀리지 않으므로 오류로 알립니다. 응답 본문과 글 내용은 남기지 않습니다.
            log.error("Google 텍스트 검사가 거절됨. status={}", e.statusCode.value())
            if (e.statusCode == UNAUTHORIZED) accessToken = null
            null
        } catch (e: RestClientException) {
            log.warn("Google 텍스트 검사 실패. cause={}", (e.cause ?: e).javaClass.name)
            null
        }

    private fun requestScores(content: String): Map<String, Double>? {
        val token = findAccessToken() ?: return null
        val request = ModerateRequest(Document(content = content))
        val response = restClient.post()
            .uri(properties.google.url)
            .headers { it.setBearerAuth(token) }
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)
            .retrieve()
            .body<ModerateResponse>()
        return response?.moderationCategories?.ifEmpty { null }?.associate { it.name to it.confidence }
    }

    // Cloud Run이 서비스 계정의 짧은 토큰을 내어 주므로 키를 만들거나 보관하지 않습니다.
    private fun findAccessToken(): String? {
        val now = clock.instant()
        accessToken?.let { if (now.isBefore(it.refreshAt)) return it.value }
        val response = restClient.get()
            .uri(properties.google.tokenUrl)
            .header("Metadata-Flavor", "Google")
            .retrieve()
            .body<TokenResponse>() ?: return null
        val refreshAt = now.plusSeconds(response.expiresInSeconds - TOKEN_MARGIN_SECONDS)
        accessToken = AccessToken(response.value, refreshAt)
        return response.value
    }

    private fun toOutcome(scores: Map<String, Double>): CheckOutcome {
        val blocked = reasonsOver(BLOCK_SCORES, scores)
        if (blocked.isNotEmpty()) return CheckOutcome(CheckLevel.BLOCK, blocked)
        val reviewed = reasonsOver(REVIEW_SCORES, scores)
        if (reviewed.isNotEmpty()) return CheckOutcome(CheckLevel.REVIEW, reviewed)
        return CheckOutcome.PASS
    }

    private fun reasonsOver(limits: Map<String, Double>, scores: Map<String, Double>): List<String> =
        limits.mapNotNull { (name, limit) ->
            val score = scores[name] ?: 0.0
            if (score >= limit) String.format(Locale.ROOT, "Google %s %.2f", name, score) else null
        }

    private fun requestFactory(): SimpleClientHttpRequestFactory {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(properties.google.connectTimeout)
        factory.setReadTimeout(properties.google.readTimeout)
        return factory
    }

    private data class AccessToken(val value: String, val refreshAt: Instant)

    companion object {
        private val log = LoggerFactory.getLogger(GoogleTextChecker::class.java)
        private val UNAUTHORIZED = HttpStatusCode.valueOf(401)
        private const val TOKEN_MARGIN_SECONDS = 60L

        // 지어낸 한국어 예문 400개로 시험해 정한 값입니다. 마약 점수는 "양초" 같은 말에도 높아 막는 데 쓰지 않습니다.
        private val BLOCK_SCORES = mapOf("Sexual" to 0.8, "Toxic" to 0.8, "Insult" to 0.7, "Profanity" to 0.7)
        private val REVIEW_SCORES =
            mapOf("Sexual" to 0.5, "Toxic" to 0.5, "Insult" to 0.5, "Profanity" to 0.5, "Illicit Drugs" to 0.7)
    }
}
