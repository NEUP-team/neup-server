package com.neup.server.moderation

import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import java.time.Clock

// Cloud Run이 서비스 계정의 짧은 토큰을 내어 주므로 키를 만들거나 보관하지 않습니다.
@Component
class GoogleAccessTokenProvider(
    private val properties: ContentCheckProperties,
    clock: Clock
) {

    private val restClient = RestClient.builder().requestFactory(requestFactory()).build()
    private val cache = AccessTokenCache(clock)

    fun find(): String? = cache.find {
        restClient.get()
            .uri(properties.google.tokenUrl)
            .header("Metadata-Flavor", "Google")
            .retrieve()
            .body<TokenResponse>()
    }

    fun clear() {
        cache.clear()
    }

    private fun requestFactory(): SimpleClientHttpRequestFactory {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(properties.google.connectTimeout)
        factory.setReadTimeout(properties.google.readTimeout)
        return factory
    }
}
