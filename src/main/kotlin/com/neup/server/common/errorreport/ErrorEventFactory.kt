package com.neup.server.common.errorreport

import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.protocol.Message
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryStackFrame
import io.sentry.protocol.SentryStackTrace

// 예외를 통째로 넘기면 메시지에 섞인 입력값과 요청 정보까지 나가므로, 보내도 되는 값만 골라 담습니다.
object ErrorEventFactory {

    private const val APP_PACKAGE = "com.neup.server"
    private const val MAX_CAUSES = 5
    private const val MAX_FRAMES = 100

    fun isAppLogger(loggerName: String): Boolean = loggerName.startsWith("$APP_PACKAGE.")

    fun create(loggerName: String, messageTemplate: String?, throwable: Throwable?, route: String?): SentryEvent {
        val event = SentryEvent()
        event.level = SentryLevel.ERROR
        event.logger = loggerName
        event.transaction = route
        // 라이브러리의 로그 문구에는 이미 값이 합쳐져 있을 수 있어 우리 코드의 문구만 보냅니다.
        if (isAppLogger(loggerName) && messageTemplate != null) {
            event.message = Message().apply { message = messageTemplate }
        }
        if (throwable != null) event.exceptions = causesOf(throwable).asReversed().map(::toSentryException)
        return event
    }

    fun keyOf(loggerName: String, messageTemplate: String?, throwable: Throwable?): String {
        if (throwable == null) return "$loggerName|$messageTemplate"
        val rootCause = causesOf(throwable).last()
        val frames = rootCause.stackTrace
        val frame = frames.firstOrNull { isAppFrame(it) } ?: frames.firstOrNull()
        return "${rootCause.javaClass.name}|$frame"
    }

    private fun causesOf(throwable: Throwable): List<Throwable> =
        generateSequence(throwable) { it.cause }.take(MAX_CAUSES).toList()

    private fun toSentryException(throwable: Throwable): SentryException {
        val exception = SentryException()
        exception.type = throwable.javaClass.name.substringAfterLast('.')
        exception.module = throwable.javaClass.packageName
        exception.stacktrace = SentryStackTrace(throwable.stackTrace.take(MAX_FRAMES).asReversed().map(::toSentryFrame))
        return exception
    }

    private fun toSentryFrame(element: StackTraceElement): SentryStackFrame {
        val frame = SentryStackFrame()
        frame.module = element.className
        frame.function = element.methodName
        frame.filename = element.fileName
        if (element.lineNumber >= 0) frame.lineno = element.lineNumber
        frame.isNative = element.isNativeMethod
        frame.isInApp = isAppFrame(element)
        return frame
    }

    private fun isAppFrame(element: StackTraceElement): Boolean = element.className.startsWith("$APP_PACKAGE.")
}
