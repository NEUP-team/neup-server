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

    @Test
    fun `운영자가 읽을 수 있는 IPv6 대역으로 적는다`() {
        assertEquals("2001:db8:0:2::/64", ClientKey.of("2001:db8:0:2::1"))
    }

    @Test
    fun `표에 적은 주소는 형태가 달라도 같은 대상으로 본다`() {
        val expected = ClientKey.of("2001:db8:1:2::1")
        assertEquals(expected, ClientKey.ofStored("2001:db8:1:2::/64"))
        assertEquals(expected, ClientKey.ofStored(" 2001:0DB8:1:2:0:0:0:9 "))
        assertEquals("203.0.113.1", ClientKey.ofStored("203.0.113.1"))
    }
}
