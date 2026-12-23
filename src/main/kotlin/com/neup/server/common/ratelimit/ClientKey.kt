package com.neup.server.common.ratelimit

import com.neup.server.common.IpAddressParser
import java.net.Inet6Address

object ClientKey {

    private const val IPV6_NETWORK_BYTES = 8

    // IPv6는 한 사람이 보통 /64 대역을 통째로 받아, 주소를 바꿔 가며 제한을 피하지 못하게 대역으로 셉니다.
    fun of(remoteAddr: String): String {
        val address = IpAddressParser.parse(remoteAddr) as? Inet6Address ?: return remoteAddr
        return address.address.take(IPV6_NETWORK_BYTES).joinToString("") { "%02x".format(it) }
    }
}
