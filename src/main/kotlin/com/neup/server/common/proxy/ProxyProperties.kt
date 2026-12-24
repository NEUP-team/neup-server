package com.neup.server.common.proxy

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI

@ConfigurationProperties("neup.proxy")
data class ProxyProperties(
    val secret: String,
    val publicUrl: URI,
    val required: Boolean
) {
    init {
        // 비워 두면 프록시를 쓰지 않는 것이고, 짧은 값은 맞힐 수 있어 시작할 때 막습니다.
        require(secret.isEmpty() || secret.toByteArray().size >= MIN_SECRET_BYTES) {
            "neup.proxy.secret은 비우거나 ${MIN_SECRET_BYTES}바이트 이상이어야 합니다."
        }
        require(!required || secret.isNotEmpty()) {
            "neup.proxy.required를 켜려면 neup.proxy.secret이 있어야 합니다."
        }
        require(publicUrl.scheme in setOf("http", "https") && !publicUrl.host.isNullOrEmpty()) {
            "neup.proxy.public-url은 http:// 또는 https://로 시작하는 주소여야 합니다."
        }
    }

    companion object {
        private const val MIN_SECRET_BYTES = 32
    }
}
