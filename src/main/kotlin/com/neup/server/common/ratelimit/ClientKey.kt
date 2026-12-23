package com.neup.server.common.ratelimit

import com.neup.server.common.IpAddressParser
import java.net.Inet6Address

object ClientKey {

    private const val IPV6_NETWORK_GROUPS = 4
    private const val BYTES_PER_GROUP = 2
    private const val IPV6_NETWORK_SUFFIX = "::/64"

    // IPv6는 한 사람이 보통 /64 대역을 통째로 받아, 주소를 바꿔 가며 제한을 피하지 못하게 대역으로 셉니다.
    fun of(remoteAddr: String): String {
        val address = IpAddressParser.parse(remoteAddr) as? Inet6Address ?: return remoteAddr
        val groups = address.address.toList().chunked(BYTES_PER_GROUP).take(IPV6_NETWORK_GROUPS)
        return groups.joinToString(":", postfix = IPV6_NETWORK_SUFFIX) { (high, low) ->
            "%02x%02x".format(high, low).trimStart('0').ifEmpty { "0" }
        }
    }

    // 운영자가 표에 IPv6 주소를 전체로 적거나 줄여 적어도 같은 대역으로 맞춥니다.
    fun ofStored(target: String): String = of(target.trim().removeSuffix("/64"))
}
