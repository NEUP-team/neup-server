package com.neup.server.common.proxy

import com.neup.server.common.ErrorCode
import com.neup.server.common.ErrorResponseWriter
import com.neup.server.common.IpAddressParser
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.web.filter.OncePerRequestFilter
import java.security.MessageDigest

class TrustedProxyFilter(
    private val properties: ProxyProperties,
    private val errorResponseWriter: ErrorResponseWriter
) : OncePerRequestFilter() {

    private val log = LoggerFactory.getLogger(javaClass)
    private val secret = properties.secret.toByteArray()

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        if (!isFromProxy(request)) {
            if (properties.required) {
                errorResponseWriter.write(response, ErrorCode.FORBIDDEN)
                return
            }
            // 거절하지 않을 때는 직접 온 요청으로 봅니다. 이때 요청이 주장하는 IP는 쓰지 않습니다.
            filterChain.doFilter(request, response)
            return
        }
        filterChain.doFilter(ProxiedRequest(request, properties.publicUrl, clientIpOf(request)), response)
    }

    private fun isFromProxy(request: HttpServletRequest): Boolean {
        if (secret.isEmpty()) return false
        val received = request.getHeader(SECRET_HEADER) ?: return false
        return MessageDigest.isEqual(received.toByteArray(), secret)
    }

    private fun clientIpOf(request: HttpServletRequest): String {
        val address = IpAddressParser.parse(request.getHeader(CLIENT_IP_HEADER).orEmpty())
        if (address == null) {
            log.warn("프록시가 보낸 요청에 올바른 사용자 IP가 없습니다.")
            request.setAttribute(UNKNOWN_CLIENT_ATTRIBUTE, true)
            return request.remoteAddr
        }
        return address.hostAddress
    }

    companion object {
        const val SECRET_HEADER = "X-Neup-Proxy-Secret"
        const val CLIENT_IP_HEADER = "X-Neup-Client-IP"
        const val UNKNOWN_CLIENT_ATTRIBUTE = "com.neup.server.proxy.unknown-client"
    }
}
