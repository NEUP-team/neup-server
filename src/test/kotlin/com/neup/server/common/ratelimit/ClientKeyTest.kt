package com.neup.server.common.ratelimit

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ClientKeyTest {

    @Test
    fun `IPv4는 주소마다 따로 센다`() {
        assertNotEquals(ClientKey.of("203.0.113.1"), ClientKey.of("203.0.113.2"))
    }

    @Test
    fun `같은 64비트 대역의 IPv6는 함께 센다`() {
        assertEquals(ClientKey.of("2001:db8:1:2::1"), ClientKey.of("2001:db8:1:2:ffff::9"))
    }

    @Test
    fun `대역이 다른 IPv6는 따로 센다`() {
        assertNotEquals(ClientKey.of("2001:db8:1:2::1"), ClientKey.of("2001:db8:1:3::1"))
    }
}
