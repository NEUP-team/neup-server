package com.neup.server.auth

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.PlainJWT
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.Executors

// 구글·카카오 대신 ID 토큰을 발급하고 공개 키를 알려 주는 로컬 서버입니다.
class FakeLoginProvider {

    private val signingKey: RSAKey = RSAKeyGenerator(KEY_BITS).keyID(KEY_ID).generate()
    private val otherKey: RSAKey = RSAKeyGenerator(KEY_BITS).keyID(KEY_ID).generate()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

    @Volatile
    var idToken: String = ""

    @Volatile
    var tokenDelay: Duration = Duration.ZERO

    // 비어 있지 않으면 토큰 대신 이 오류로 답합니다.
    @Volatile
    var tokenError: String = ""

    @Volatile
    var jwkSetDelay: Duration = Duration.ZERO

    @Volatile
    var userInfoRequestCount: Int = 0
        private set

    @Volatile
    var userInfoDelay: Duration = Duration.ZERO

    val tokenUri: String = "${baseUrl()}/token"
    val jwkSetUri: String = "${baseUrl()}/jwks"
    val userInfoUri: String = "${baseUrl()}/userinfo"

    init {
        server.executor = Executors.newCachedThreadPool { task -> Thread(task).apply { isDaemon = true } }
        server.createContext("/token") { exchange ->
            Thread.sleep(tokenDelay)
            if (tokenError.isNotEmpty()) {
                respond(exchange, """{"error":"$tokenError"}""", status = 400)
                return@createContext
            }
            respond(exchange, """{"access_token":"access","token_type":"Bearer","expires_in":60,"id_token":"$idToken"}""")
        }
        server.createContext("/jwks") { exchange ->
            Thread.sleep(jwkSetDelay)
            respond(exchange, JWKSet(signingKey.toPublicJWK()).toString())
        }
        server.createContext("/userinfo") { exchange ->
            userInfoRequestCount += 1
            Thread.sleep(userInfoDelay)
            respond(exchange, """{"sub":"${SignedJWT.parse(idToken).jwtClaimsSet.subject}"}""")
        }
        server.start()
    }

    fun sign(claims: JWTClaimsSet): String = sign(claims, signingKey)

    // 키 번호는 같고 키는 다른, 남이 만든 토큰입니다.
    fun signWithOtherKey(claims: JWTClaimsSet): String = sign(claims, otherKey)

    fun withoutSignature(claims: JWTClaimsSet): String = PlainJWT(claims).serialize()

    // 누구나 볼 수 있는 공개 키를 비밀 키처럼 써서 서명한 토큰입니다.
    fun signWithPublicKeyAsSecret(claims: JWTClaimsSet): String {
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.HS256).keyID(KEY_ID).build(), claims)
        jwt.sign(MACSigner(signingKey.toRSAPublicKey().encoded))
        return jwt.serialize()
    }

    private fun sign(claims: JWTClaimsSet, key: RSAKey): String {
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims)
        jwt.sign(RSASSASigner(key))
        return jwt.serialize()
    }

    private fun respond(exchange: HttpExchange, body: String, status: Int = 200) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun baseUrl(): String = "http://${server.address.hostString}:${server.address.port}"

    companion object {
        private const val KEY_ID = "test-key"
        private const val KEY_BITS = 2048
    }
}
