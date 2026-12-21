package com.neup.server.auth

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.stereotype.Component
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputFilter
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// Cloud Run은 인스턴스가 여러 개라 세션에 두면 로그인 도중 다른 인스턴스로 가면 실패합니다. 그래서 서명한 쿠키에 둡니다.
@Component
class CookieOAuth2AuthorizationRequestRepository(
    private val properties: AuthProperties,
    private val clock: Clock
) : AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    private val signingKey = SecretKeySpec(deriveKey(properties.tokenSecret), HMAC_ALGORITHM)

    override fun loadAuthorizationRequest(request: HttpServletRequest): OAuth2AuthorizationRequest? {
        val value = request.cookies?.firstOrNull { it.name == COOKIE_NAME }?.value ?: return null
        return decode(value)
    }

    override fun saveAuthorizationRequest(
        authorizationRequest: OAuth2AuthorizationRequest,
        request: HttpServletRequest,
        response: HttpServletResponse
    ) {
        writeCookie(response, encode(authorizationRequest), VALIDITY)
    }

    override fun removeAuthorizationRequest(
        request: HttpServletRequest,
        response: HttpServletResponse
    ): OAuth2AuthorizationRequest? {
        val authorizationRequest = loadAuthorizationRequest(request)
        writeCookie(response, "", Duration.ZERO)
        return authorizationRequest
    }

    private fun encode(authorizationRequest: OAuth2AuthorizationRequest): String {
        val expiresAt = clock.instant().plus(VALIDITY).epochSecond
        val serialized = ByteArrayOutputStream().use { bytes ->
            ObjectOutputStream(bytes).use { it.writeObject(authorizationRequest) }
            bytes.toByteArray()
        }
        val payload = ByteBuffer.allocate(Long.SIZE_BYTES + serialized.size).putLong(expiresAt).put(serialized).array()
        val signed = sign(payload) + payload
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signed)
    }

    private fun decode(value: String): OAuth2AuthorizationRequest? {
        val signed = runCatching { Base64.getUrlDecoder().decode(value) }.getOrNull() ?: return null
        if (signed.size <= SIGNATURE_BYTES + Long.SIZE_BYTES) return null
        val signature = signed.copyOfRange(0, SIGNATURE_BYTES)
        val payload = signed.copyOfRange(SIGNATURE_BYTES, signed.size)
        // 서명이 맞는 값만 역직렬화해, 조작한 쿠키로 임의 객체를 만들게 하는 공격을 막습니다.
        if (!MessageDigest.isEqual(signature, sign(payload))) return null
        val buffer = ByteBuffer.wrap(payload)
        if (buffer.getLong() < clock.instant().epochSecond) return null
        val serialized = ByteArray(buffer.remaining()).also { buffer.get(it) }
        return runCatching {
            ObjectInputStream(ByteArrayInputStream(serialized)).use { input ->
                input.objectInputFilter = DESERIALIZATION_FILTER
                input.readObject() as OAuth2AuthorizationRequest
            }
        }.getOrNull()
    }

    private fun sign(payload: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(signingKey)
        return mac.doFinal(payload)
    }

    private fun writeCookie(response: HttpServletResponse, value: String, maxAge: Duration) {
        val cookie = ResponseCookie.from(COOKIE_NAME, value)
            .httpOnly(true)
            .secure(properties.cookieSecure)
            .sameSite("Lax")
            .path("/")
            .maxAge(maxAge)
            .build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    companion object {
        const val COOKIE_NAME = "oauth2_auth_request"
        private const val HMAC_ALGORITHM = "HmacSHA256"
        private const val SIGNATURE_BYTES = 32
        private const val KEY_PURPOSE = "oauth2-authorization-request"
        private val VALIDITY: Duration = Duration.ofMinutes(5)
        private val DESERIALIZATION_FILTER: ObjectInputFilter = ObjectInputFilter.Config.createFilter(
            "maxdepth=10;maxrefs=1000;maxbytes=8192;org.springframework.security.**;java.util.*;java.lang.*;!*"
        )

        // 액세스 토큰 서명 키를 그대로 쓰지 않고 용도별 키를 따로 만듭니다.
        private fun deriveKey(secret: String): ByteArray {
            val mac = Mac.getInstance(HMAC_ALGORITHM)
            mac.init(SecretKeySpec(secret.toByteArray(), HMAC_ALGORITHM))
            return mac.doFinal(KEY_PURPOSE.toByteArray())
        }
    }
}
