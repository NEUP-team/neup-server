package com.neup.server.auth

import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

// 서명 키 하나를 여러 용도에 그대로 쓰지 않고, 용도마다 다른 키를 만들어 한 용도의 서명을 다른 곳에 쓰지 못하게 합니다.
object TokenKeys {

    private const val HMAC_ALGORITHM = "HmacSHA256"

    fun derive(secret: String, purpose: String): SecretKey {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(secret.toByteArray(), HMAC_ALGORITHM))
        return SecretKeySpec(mac.doFinal(purpose.toByteArray()), HMAC_ALGORITHM)
    }
}
