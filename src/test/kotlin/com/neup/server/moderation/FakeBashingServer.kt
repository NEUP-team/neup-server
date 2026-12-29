package com.neup.server.moderation

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class FakeBashingServer : AutoCloseable {

    val requests = CopyOnWriteArrayList<ReceivedRequest>()
    val tokenRequests = AtomicInteger()

    @Volatile
    var respond: (HttpExchange) -> Unit = {}

    @Volatile
    var respondGoogle: (HttpExchange) -> Unit = {}

    @Volatile
    var respondToken: (HttpExchange) -> Unit = { it.reply(200, """{"access_token":"test-token","expires_in":3599}""") }

    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val address = "http://127.0.0.1:${server.address.port}"
    val aiUrl = "$address/projects/{projectId}/ai:rawPredict"
    val googleUrl = "$address/google"
    val tokenUrl = "$address/token"

    init {
        server.createContext("/token") { exchange ->
            tokenRequests.incrementAndGet()
            respondToken(exchange)
        }
        server.createContext("/google") { exchange ->
            exchange.requestBody.readAllBytes()
            respondGoogle(exchange)
        }
        server.createContext("/projects") { exchange ->
            val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            val authorization = exchange.requestHeaders.getFirst("Authorization")
            requests += ReceivedRequest(exchange.requestURI.path, authorization, body)
            respond(exchange)
        }
        server.executor = executor
        server.start()
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    class ReceivedRequest(val path: String, val authorization: String?, val body: String)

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

        fun HttpExchange.score(confidence: Double) {
            reply(200, """{"moderationCategories":[{"name":"Insult","confidence":$confidence}]}""")
        }
    }
}
