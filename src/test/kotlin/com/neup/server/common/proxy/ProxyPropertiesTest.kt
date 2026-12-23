package com.neup.server.common.proxy

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.URI

class ProxyPropertiesTest {

    private val publicUrl = URI.create("https://front.example")

    @Test
    fun `비밀 값은 비워 둘 수 있다`() {
        ProxyProperties("", publicUrl)
    }

    @Test
    fun `짧은 비밀 값으로는 서버가 켜지지 않는다`() {
        assertThrows<IllegalArgumentException> { ProxyProperties("a".repeat(31), publicUrl) }
    }

    @Test
    fun `화면 주소가 웹 주소가 아니면 서버가 켜지지 않는다`() {
        assertThrows<IllegalArgumentException> { ProxyProperties("", URI.create("front.example")) }
    }
}
