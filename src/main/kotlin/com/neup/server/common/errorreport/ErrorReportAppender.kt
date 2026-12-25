package com.neup.server.common.errorreport

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxy
import ch.qos.logback.core.UnsynchronizedAppenderBase
import io.sentry.Sentry
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.servlet.HandlerMapping

class ErrorReportAppender(private val limiter: ErrorReportLimiter) : UnsynchronizedAppenderBase<ILoggingEvent>() {

    override fun append(event: ILoggingEvent) {
        if (!event.level.isGreaterOrEqual(Level.ERROR)) return
        val throwable = (event.throwableProxy as? ThrowableProxy)?.throwable
        // DB 중복 값처럼 정상으로 처리한 일도 라이브러리가 예외 없이 오류로 남기므로, 그런 로그는 보내지 않습니다.
        if (throwable == null && !ErrorEventFactory.isAppLogger(event.loggerName)) return
        if (!limiter.tryAcquire(ErrorEventFactory.keyOf(event.loggerName, event.message, throwable))) return
        Sentry.captureEvent(ErrorEventFactory.create(event.loggerName, event.message, throwable, currentRoute()))
    }

    // 실제 주소에는 검색 값이 들어 있을 수 있어 `/posts/{postId}` 같은 경로 모양만 씁니다.
    private fun currentRoute(): String? {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return null
        val pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) ?: return null
        return "${request.method} $pattern"
    }
}
