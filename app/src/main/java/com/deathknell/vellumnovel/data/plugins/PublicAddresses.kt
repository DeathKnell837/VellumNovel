package com.deathknell.vellumnovel.data.plugins

import okhttp3.HttpUrl
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Which places on the network a plugin may talk to. Tests replace it, the app never does. */
interface AddressRules {
    /** Looks at the address as written, before anything is asked of the network. */
    fun allowsUrl(url: HttpUrl): Boolean

    /** Looks at where the name really leads. Asked again for every redirect. */
    fun allowsAddress(address: InetAddress): Boolean
}

/** Only the open internet: never this phone, never the home or work network it is on. */
object PublicAddresses : AddressRules {
    private val PLAIN_NUMBERS = Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}|.*:.*")

    /** "0x7f.1" and "2130706433" are other ways to write 127.0.0.1. No real site is written like that. */
    private val ODD_NUMBERS = Regex("(.*\\.)?([0-9]+|0x[0-9a-f]*)")
    private val HOME_NAMES = listOf("localhost", "local", "lan", "home", "internal", "intranet", "corp", "home.arpa", "localdomain")

    override fun allowsUrl(url: HttpUrl): Boolean {
        if (url.scheme != "http" && url.scheme != "https") return false
        if (url.port != 80 && url.port != 443 && url.port < 1024) return false
        val host = url.host.trimEnd('.').lowercase()
        // For a host made of numbers this reads the numbers and asks no name server.
        if (PLAIN_NUMBERS.matches(host)) return runCatching { allowsAddress(InetAddress.getByName(host)) }.getOrDefault(false)
        return '.' in host && !ODD_NUMBERS.matches(host) && HOME_NAMES.none { host == it || host.endsWith(".$it") }
    }

    override fun allowsAddress(address: InetAddress): Boolean {
        val b = address.address.map { it.toInt() and 0xFF }
        val open = when (address) {
            is Inet4Address -> openV4(b)
            is Inet6Address -> openV6(b)
            else -> false
        }
        return open && runCatching { NetworkInterface.getByInetAddress(address) == null }.getOrDefault(true)
    }

    private fun openV4(b: List<Int>): Boolean = when {
        b[0] == 0 || b[0] == 10 || b[0] == 127 || b[0] >= 224 -> false
        b[0] == 100 && b[1] in 64..127 -> false
        b[0] == 169 && b[1] == 254 -> false
        b[0] == 172 && b[1] in 16..31 -> false
        b[0] == 192 && b[1] == 168 -> false
        b[0] == 192 && b[1] == 0 && (b[2] == 0 || b[2] == 2) -> false
        b[0] == 192 && b[1] == 88 && b[2] == 99 -> false
        b[0] == 198 && (b[1] == 18 || b[1] == 19) -> false
        b[0] == 198 && b[1] == 51 && b[2] == 100 -> false
        b[0] == 203 && b[1] == 0 && b[2] == 113 -> false
        else -> true
    }

    private fun openV6(b: List<Int>): Boolean {
        // 64:ff9b::/96 is how phones on IPv6-only mobile networks reach IPv4 sites.
        if (b.take(12) == listOf(0x00, 0x64, 0xFF, 0x9B, 0, 0, 0, 0, 0, 0, 0, 0)) return openV4(b.drop(12))
        if (b[0] == 0x20 && b[1] == 0x02) return openV4(b.subList(2, 6))
        if (b[0] !in 0x20..0x3F) return false
        if (b[0] == 0x20 && b[1] == 0x01 && (b[2] < 0x02 || (b[2] == 0x0D && b[3] == 0xB8))) return false
        return !(b[0] == 0x3F && b[1] == 0xFF)
    }
}
