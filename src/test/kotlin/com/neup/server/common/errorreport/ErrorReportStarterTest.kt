package com.neup.server.common.errorreport

import io.sentry.Sentry
import org.junit.jupiter.api.Test
import java.time.Clock
import kotlin.test.assertFalse

class ErrorReportStarterTest {

    @Test
    fun `주소가 비어 있으면 보내지 않는다`() {
        val starter = starter("")
        starter.start()

        assertFalse(Sentry.isEnabled())
        starter.stop()
    }

    @Test
    fun `주소가 잘못돼도 예외 없이 넘어가고 보내지 않는다`() {
        val starter = starter("not-a-dsn")
        starter.start()

        assertFalse(Sentry.isEnabled())
        starter.stop()
    }

    private fun starter(dsn: String): ErrorReportStarter {
        val properties = ErrorReportProperties(
            dsn = dsn,
            environment = "test",
            release = "",
            maxSameErrorsPerDay = 10,
            maxErrorsPerDay = 100
        )
        return ErrorReportStarter(properties, ErrorReportLimiter(properties, Clock.systemUTC()))
    }
}
