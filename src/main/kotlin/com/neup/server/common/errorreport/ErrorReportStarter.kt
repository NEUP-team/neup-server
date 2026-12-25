package com.neup.server.common.errorreport

import ch.qos.logback.classic.Logger
import io.sentry.Sentry
import io.sentry.SentryOptions
import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class ErrorReportStarter(
    private val properties: ErrorReportProperties,
    limiter: ErrorReportLimiter
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val rootLogger = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
    private val appender = ErrorReportAppender(limiter)

    @PostConstruct
    fun start() {
        if (properties.dsn.isBlank()) return
        try {
            Sentry.init { configure(it) }
        } catch (_: IllegalArgumentException) {
            // 오류 전송은 부가 기능이라 주소가 잘못돼도 서버는 켭니다. 예외에는 주소가 들어 있어 남기지 않습니다.
            log.error("Sentry 주소가 올바르지 않아 오류를 보내지 않습니다.")
            return
        }
        appender.context = rootLogger.loggerContext
        appender.start()
        rootLogger.addAppender(appender)
    }

    @PreDestroy
    fun stop() {
        if (!appender.isStarted) return
        rootLogger.detachAppender(appender)
        appender.stop()
        Sentry.close()
    }

    private fun configure(options: SentryOptions) {
        options.dsn = properties.dsn
        options.environment = properties.environment
        options.release = properties.release.ifBlank { null }
        options.isSendDefaultPii = false
        options.isAttachServerName = false
        options.isAttachStacktrace = false
        options.isSendModules = false
        options.isSendClientReports = false
        options.isEnableUncaughtExceptionHandler = false
        // 서버가 꺼질 때 stop()이 남은 오류를 보내고 닫습니다.
        options.isEnableShutdownHook = false
        options.connectionTimeoutMillis = CONNECT_TIMEOUT_MILLIS
        options.readTimeoutMillis = READ_TIMEOUT_MILLIS
        options.shutdownTimeoutMillis = SHUTDOWN_TIMEOUT_MILLIS
    }

    companion object {
        private const val CONNECT_TIMEOUT_MILLIS = 3000
        private const val READ_TIMEOUT_MILLIS = 5000
        private const val SHUTDOWN_TIMEOUT_MILLIS = 2000L
    }
}
