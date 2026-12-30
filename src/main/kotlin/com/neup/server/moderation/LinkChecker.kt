package com.neup.server.moderation

import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import java.util.concurrent.Callable
import java.util.concurrent.Executors

// 주소를 직접 열지 않고, Google이 악성 코드나 피싱으로 의심하는 주소인지만 물어봅니다. 실패하면 null이고 다시 시도하지 않습니다.
@Component
class LinkChecker(
    contentCheckProperties: ContentCheckProperties,
    private val accessTokenProvider: GoogleAccessTokenProvider
) {

    private val properties = contentCheckProperties.link
    private val restClient = RestClient.builder().requestFactory(requestFactory()).build()
    private val executor = Executors.newVirtualThreadPerTaskExecutor()

    // 한 번에 주소 하나만 물어볼 수 있어, 주소마다 동시에 보내고 바로 돌아옵니다.
    fun start(links: List<String>): List<RunningCheck> {
        val deadline = System.nanoTime() + properties.timeout.toNanos()
        return links.map { link -> RunningCheck(NAME, executor.submit(Callable { check(link) }), deadline) }
    }

    @PreDestroy
    fun close() {
        executor.shutdownNow()
    }

    private fun check(link: String): CheckOutcome? =
        try {
            val outcome = request(link)?.let { toOutcome(it) }
            if (outcome == null) log.warn("링크 검사 응답을 알 수 없음")
            outcome
        } catch (e: HttpClientErrorException) {
            // 예외 메시지에 주소가 들어 있어 상태만 남깁니다.
            if (e.statusCode in SETTING_ERRORS) {
                log.error("링크 검사가 거절됨. status={}", e.statusCode.value())
            } else {
                // 이상한 주소를 넣어 일부러 낼 수 있는 오류라 알림을 보내지 않습니다.
                log.warn("링크 검사를 하지 못함. status={}", e.statusCode.value())
            }
            if (e.statusCode == HttpStatus.UNAUTHORIZED) accessTokenProvider.clear()
            null
        } catch (e: RestClientException) {
            log.warn("링크 검사 실패. cause={}", (e.cause ?: e).javaClass.name)
            null
        }

    private fun request(link: String): LinkCheckResponse? {
        val token = accessTokenProvider.find() ?: return null
        // # 뒤는 브라우저 안에서만 쓰는 값이라 판단에 필요 없으므로 보내지 않습니다.
        val address = link.substringBefore("#")
        return restClient.get()
            .uri("${properties.url}?$THREAT_TYPES_QUERY&uri={address}", address)
            .headers { it.setBearerAuth(token) }
            .retrieve()
            .body<LinkCheckResponse>()
    }

    private fun toOutcome(response: LinkCheckResponse): CheckOutcome? {
        if (response.threat == null) return CheckOutcome.PASS
        val threatTypes = response.threat.threatTypes.orEmpty()
        if (threatTypes.isEmpty()) return null
        return CheckOutcome(CheckLevel.BLOCK, threatTypes.map { "$FOUND $it" })
    }

    private fun requestFactory(): SimpleClientHttpRequestFactory {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(properties.timeout)
        factory.setReadTimeout(properties.timeout)
        return factory
    }

    companion object {
        private val log = LoggerFactory.getLogger(LinkChecker::class.java)
        private const val NAME = "링크 검사"
        private const val FOUND = "위험한 링크 의심"
        private val SETTING_ERRORS = setOf(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND)
        private val THREAT_TYPES_QUERY = listOf("MALWARE", "SOCIAL_ENGINEERING", "UNWANTED_SOFTWARE")
            .joinToString("&") { "threatTypes=$it" }
    }
}
