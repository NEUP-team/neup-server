package com.neup.server.common.requestsize

import com.neup.server.common.ErrorCode
import com.neup.server.common.ErrorResponseWriter
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.filter.OncePerRequestFilter
import java.io.IOException

class RequestSizeLimitFilter(
    private val properties: RequestSizeProperties,
    private val errorResponseWriter: ErrorResponseWriter
) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        if (request.contentLengthLong > properties.maxBodyBytes) {
            errorResponseWriter.write(response, ErrorCode.PAYLOAD_TOO_LARGE)
            return
        }
        // 길이를 알리지 않는(chunked) 본문도 끝없이 읽지 않도록 읽는 양을 셉니다.
        filterChain.doFilter(LimitedBodyRequest(request, properties.maxBodyBytes), response)
    }

    private class LimitedBodyRequest(
        request: HttpServletRequest,
        private val maxBytes: Long
    ) : HttpServletRequestWrapper(request) {

        private val limitedStream by lazy { LimitedInputStream(super.getInputStream(), maxBytes) }

        override fun getInputStream(): ServletInputStream = limitedStream
    }

    private class LimitedInputStream(
        private val delegate: ServletInputStream,
        private val maxBytes: Long
    ) : ServletInputStream() {

        private var readBytes = 0L

        override fun read(): Int {
            val value = delegate.read()
            if (value != -1) count(1)
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val readCount = delegate.read(b, off, len)
            if (readCount > 0) count(readCount.toLong())
            return readCount
        }

        override fun isFinished(): Boolean = delegate.isFinished

        override fun isReady(): Boolean = delegate.isReady

        override fun setReadListener(readListener: ReadListener) = delegate.setReadListener(readListener)

        private fun count(bytes: Long) {
            readBytes += bytes
            if (readBytes > maxBytes) throw IOException("요청 본문이 상한을 넘었습니다.")
        }
    }
}
