package com.neup.server.moderation

import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import java.time.Clock
import java.time.Instant

// Cloud Run이 서비스 계정의 짧은 토큰을 내어 주므로 키를 만들거나 보관하지 않습니다.
@Component
class GoogleAccessTokenProvider(
    private val properties: ContentCheckProperties,
    private val clock: Clock
) {

    private val restClient = RestClient.builder().requestFactory(requestFactory()).build()

    @Volatile
    private var accessToken: AccessToken? = null

    fun find(): String? {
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

    fun clear() {
        accessToken = null
    }

    private fun requestFactory(): SimpleClientHttpRequestFactory {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(properties.google.connectTimeout)
        factory.setReadTimeout(properties.google.readTimeout)
        return factory
    }

    private data class AccessToken(val value: String, val refreshAt: Instant)

    companion object {
        private const val TOKEN_MARGIN_SECONDS = 60L
    }
}
