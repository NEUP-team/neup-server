package com.neup.server.common

import java.net.InetAddress
import java.net.UnknownHostException

object IpAddressParser {

    private const val MAX_LENGTH = 45
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private val IPV6 = Regex("""[0-9a-fA-F:.]*:[0-9a-fA-F:.]*""")

    fun parse(value: String): InetAddress? {
        // InetAddress는 IP 모양이 아닌 값을 DNS로 찾으므로 모양을 먼저 확인합니다.
        if (value.length > MAX_LENGTH || !(IPV4.matches(value) || IPV6.matches(value))) return null
        return try {
            InetAddress.getByName(value)
        } catch (_: UnknownHostException) {
            null
        }
    }
}
