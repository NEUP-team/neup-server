package com.neup.server.moderation

import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

// 욕설 없이 최애를 깎아내리는 말을 AI로 찾습니다. 실패하면 null이고, 비용이 늘지 않게 다시 시도하지 않습니다.
@Component
class BashingChecker(
    contentCheckProperties: ContentCheckProperties,
    private val accessTokenProvider: GoogleAccessTokenProvider,
    private val objectMapper: ObjectMapper
) {

    private val properties = contentCheckProperties.bashing
    private val restClient = RestClient.builder().requestFactory(requestFactory()).build()
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val postRules = readRules("bashing-rules-post.md")
    private val commentRules = readRules("bashing-rules-comment.md")

    // 다른 검사와 동시에 기다리게, 보내기만 하고 바로 돌아옵니다.
    fun start(input: BashingInput): RunningCheck {
        val deadline = System.nanoTime() + properties.timeout.toNanos()
        return RunningCheck(executor.submit(Callable { check(input) }), deadline)
    }

    @PreDestroy
    fun close() {
        executor.shutdownNow()
    }

    private fun check(input: BashingInput): CheckOutcome? =
        try {
            val outcome = requestLabel(input)?.let { toOutcome(it) }
            if (outcome == null) log.warn("AI 비난 검사 응답에 정해진 답이 없음")
            outcome
        } catch (e: HttpClientErrorException) {
            if (e.statusCode == HttpStatus.TOO_MANY_REQUESTS) {
                log.warn("AI 비난 검사가 할당량을 넘음")
            } else {
                // 권한이나 설정이 틀리면 저절로 풀리지 않으므로 오류로 알립니다. 응답 본문과 글 내용은 남기지 않습니다.
                log.error("AI 비난 검사가 거절됨. status={}", e.statusCode.value())
            }
            if (e.statusCode == HttpStatus.UNAUTHORIZED) accessTokenProvider.clear()
            null
        } catch (e: RestClientException) {
            log.warn("AI 비난 검사 실패. cause={}", (e.cause ?: e).javaClass.name)
            null
        }

    private fun requestLabel(input: BashingInput): String? {
        val token = accessTokenProvider.find() ?: return null
        val rules = if (input.comment == null) postRules else commentRules
        // JSON으로 감싸, 글에 따옴표나 칸 이름을 넣어 다른 칸처럼 꾸미지 못하게 합니다.
        val request = BashingRequest(
            system = rules,
            messages = listOf(BashingMessage(objectMapper.writeValueAsString(input)))
        )
        val response = restClient.post()
            .uri(properties.url, properties.projectId)
            .headers { it.setBearerAuth(token) }
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)
            .retrieve()
            .body<BashingResponse>()
        // 거절하거나 길이 제한에 걸려 멈춘 답은 믿지 않습니다.
        if (response?.stopReason != COMPLETED) return null
        return response.content?.lastOrNull { it.type == "text" }?.text?.trim()
    }

    private fun toOutcome(label: String): CheckOutcome? =
        when (label) {
            "BLOCK" -> CheckOutcome(if (properties.blockEnabled) CheckLevel.BLOCK else CheckLevel.REVIEW, listOf(BASHING))
            "REVIEW" -> CheckOutcome(CheckLevel.REVIEW, listOf(MAYBE_BASHING))
            "ALLOW" -> CheckOutcome.PASS
            else -> null
        }

    private fun readRules(name: String): String =
        ClassPathResource("moderation/$name").getContentAsString(Charsets.UTF_8)

    private fun requestFactory(): SimpleClientHttpRequestFactory {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(properties.timeout)
        factory.setReadTimeout(properties.timeout)
        return factory
    }

    class RunningCheck(
        private val future: Future<CheckOutcome?>,
        private val deadline: Long
    ) {

        // 연결, 토큰, 응답을 모두 합친 시간을 막습니다. 답을 조금씩 흘려보내면 읽기 제한만으로는 끝나지 않습니다.
        fun await(): CheckOutcome? =
            try {
                future.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
            } catch (_: TimeoutException) {
                log.warn("AI 비난 검사가 제때 끝나지 않음")
                cancel()
                null
            } catch (e: ExecutionException) {
                log.error("AI 비난 검사 중 예상하지 못한 오류. cause={}", (e.cause ?: e).javaClass.name)
                null
            }

        fun cancel() {
            future.cancel(true)
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(BashingChecker::class.java)
        private const val COMPLETED = "end_turn"
        private const val BASHING = "AI 최애 비난"
        private const val MAYBE_BASHING = "AI 최애 비난 의심"
    }
}
