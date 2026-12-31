package com.neup.server.moderation

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class FakeAiServer : AutoCloseable {

    val requests = CopyOnWriteArrayList<ReceivedRequest>()
    val linkRequests = CopyOnWriteArrayList<ReceivedLinkRequest>()
    val tokenRequests = AtomicInteger()
    val aiTokenRequests = CopyOnWriteArrayList<ReceivedTokenRequest>()

    @Volatile
    var respond: (HttpExchange) -> Unit = {}

    @Volatile
    var respondGoogle: (HttpExchange) -> Unit = {}

    @Volatile
    var respondLink: (HttpExchange) -> Unit = { it.reply(200, "{}") }

    @Volatile
    var respondToken: (HttpExchange) -> Unit = { it.reply(200, """{"access_token":"test-token","expires_in":3599}""") }

    @Volatile
    var respondIdentityToken: (HttpExchange) -> Unit = { it.reply(200, "test-identity-token") }

    @Volatile
    var respondAiToken: (HttpExchange) -> Unit = { it.reply(200, """{"access_token":"test-ai-token","expires_in":600}""") }

    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val address = "http://127.0.0.1:${server.address.port}"
    val aiUrl = "$address/v1/messages"
    val identityTokenUrl = "$address/identity?audience=https://api.anthropic.com&format=full"
    val aiTokenUrl = "$address/v1/oauth/token"
    val googleUrl = "$address/google"
    val linkUrl = "$address/uris:search"
    val tokenUrl = "$address/token"

    init {
        server.createContext("/token") { exchange ->
            tokenRequests.incrementAndGet()
            respondToken(exchange)
        }
        server.createContext("/identity") { exchange ->
            val isExpected = exchange.requestHeaders.getFirst("Metadata-Flavor") == "Google" &&
                exchange.requestURI.query == "audience=https://api.anthropic.com&format=full"
            if (isExpected) respondIdentityToken(exchange) else exchange.reply(403, "")
        }
        server.createContext("/v1/oauth/token") { exchange ->
            val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            val beta = exchange.requestHeaders["anthropic-beta"].orEmpty()
            aiTokenRequests += ReceivedTokenRequest(exchange.requestHeaders.getFirst("Content-Type"), beta, body)
            respondAiToken(exchange)
        }
        server.createContext("/google") { exchange ->
            exchange.requestBody.readAllBytes()
            respondGoogle(exchange)
        }
        server.createContext("/uris:search") { exchange ->
            val authorization = exchange.requestHeaders.getFirst("Authorization")
            linkRequests += ReceivedLinkRequest(exchange.requestMethod, authorization, exchange.requestURI.rawQuery)
            respondLink(exchange)
        }
        server.createContext("/v1/messages") { exchange ->
            val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            val authorization = exchange.requestHeaders.getFirst("Authorization")
            requests += ReceivedRequest(
                version = exchange.requestHeaders.getFirst("anthropic-version"),
                beta = exchange.requestHeaders.getFirst("anthropic-beta"),
                authorization = authorization,
                body = body
            )
            respond(exchange)
        }
        server.executor = executor
        server.start()
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    class ReceivedTokenRequest(val contentType: String?, val beta: List<String>, val body: String)

    class ReceivedRequest(val version: String?, val beta: String?, val authorization: String?, val body: String)

    class ReceivedLinkRequest(val method: String, val authorization: String?, rawQuery: String) {
        private val parameters = rawQuery.split("&").map { parameter ->
            val value = URLDecoder.decode(parameter.substringAfter("="), Charsets.UTF_8)
            parameter.substringBefore("=") to value
        }
        val address = valuesOf("uri").single()

        fun valuesOf(name: String): List<String> = parameters.filter { it.first == name }.map { it.second }
    }

    companion object {
        fun HttpExchange.reply(status: Int, body: String) {
            val bytes = body.toByteArray()
            responseHeaders.add("Content-Type", "application/json")
            sendResponseHeaders(status, bytes.size.toLong())
            responseBody.use { it.write(bytes) }
        }

        fun HttpExchange.answer(label: String, stopReason: String = "end_turn") {
            val content = """[{"type":"thinking","thinking":"","signature":"x"},{"type":"text","text":"$label"}]"""
            reply(200, """{"type":"message","content":$content,"stop_reason":"$stopReason"}""")
        }

        fun HttpExchange.threat(vararg types: String) {
            val threatTypes = types.joinToString(",") { "\"$it\"" }
            reply(200, """{"threat":{"threatTypes":[$threatTypes],"expireTime":"2026-12-30T00:00:00Z"}}""")
        }

        fun HttpExchange.score(confidence: Double) {
            reply(200, """{"moderationCategories":[{"name":"Insult","confidence":$confidence}]}""")
        }
    }
}
