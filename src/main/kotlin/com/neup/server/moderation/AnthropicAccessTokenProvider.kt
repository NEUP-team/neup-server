package com.neup.server.moderation

import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import java.time.Clock

// Cloud Run이 내어 주는 서비스 계정의 신분 확인 토큰을 Anthropic의 짧은 토큰으로 바꿉니다. 새어 나갈 API 키를 만들거나 보관하지 않습니다.
@Component
class AnthropicAccessTokenProvider(
    contentCheckProperties: ContentCheckProperties,
    clock: Clock
) {

    private val properties = contentCheckProperties.ai
    private val restClient = RestClient.builder().requestFactory(requestFactory()).build()
    private val cache = AccessTokenCache(clock)

    fun find(): String? = cache.find {
        findIdentityToken()?.let { exchange(it) }
    }

    fun clear() {
        cache.clear()
    }

    private fun findIdentityToken(): String? =
        restClient.get()
            .uri(properties.identityTokenUrl)
            .header("Metadata-Flavor", "Google")
            .retrieve()
            .body<String>()

    private fun exchange(identityToken: String): TokenResponse? =
        restClient.post()
            .uri(properties.tokenUrl)
            .header("anthropic-beta", OAUTH_BETA, FEDERATION_BETA)
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                AiTokenRequest(
                    assertion = identityToken,
                    federationRuleId = properties.federationRuleId,
                    organizationId = properties.organizationId
                )
            )
            .retrieve()
            .body<TokenResponse>()

    private fun requestFactory(): SimpleClientHttpRequestFactory {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(properties.timeout)
        factory.setReadTimeout(properties.timeout)
        return factory
    }

    companion object {
        // 이렇게 받은 토큰으로 부를 때도 필요합니다.
        const val OAUTH_BETA = "oauth-2025-04-20"
        private const val FEDERATION_BETA = "oidc-federation-2026-04-01"
    }
}
