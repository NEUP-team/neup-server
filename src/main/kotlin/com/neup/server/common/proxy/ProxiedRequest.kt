package com.neup.server.common.proxy

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import java.net.URI

class ProxiedRequest(
    request: HttpServletRequest,
    private val publicUrl: URI,
    private val clientIp: String
) : HttpServletRequestWrapper(request) {

    override fun getRemoteAddr(): String = clientIp

    override fun getRemoteHost(): String = clientIp

    override fun getScheme(): String = publicUrl.scheme

    override fun isSecure(): Boolean = publicUrl.scheme == HTTPS

    override fun getServerName(): String = publicUrl.host

    override fun getServerPort(): Int {
        if (publicUrl.port != UNDEFINED_PORT) return publicUrl.port
        return if (isSecure) HTTPS_PORT else HTTP_PORT
    }

    override fun getRequestURL(): StringBuffer = StringBuffer("$scheme://${publicUrl.authority}$requestURI")

    companion object {
        private const val HTTPS = "https"
        private const val UNDEFINED_PORT = -1
        private const val HTTP_PORT = 80
        private const val HTTPS_PORT = 443
    }
}
