package com.neup.server.common

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IpAddressParserTest {

    @Test
    fun `IPv4와 IPv6를 읽는다`() {
        assertEquals("203.0.113.7", IpAddressParser.parse("203.0.113.7")?.hostAddress)
        assertEquals("2001:db8:0:0:0:0:0:1", IpAddressParser.parse("2001:db8::1")?.hostAddress)
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["", " ", "localhost", "evil.example", "abcd", "999.1.1.1", "1.2.3.4, 5.6.7.8", "2001:db8::1%eth0", ":::", "1.2.3.4\n"]
    )
    fun `IP가 아닌 값은 받지 않는다`(value: String) {
        assertNull(IpAddressParser.parse(value))
    }

    @Test
    fun `아주 긴 값은 받지 않는다`() {
        assertNull(IpAddressParser.parse(":".repeat(10_000)))
    }
}
