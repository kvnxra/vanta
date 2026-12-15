package org.openstream.player.data.network

import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException

class Ipv4OnlyDns(
    private val delegate: Dns = Dns.SYSTEM,
    private val strict: Boolean = false
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val resolved = delegate.lookup(hostname)
        val ipv4 = resolved.filterIsInstance<Inet4Address>()
        if (ipv4.isNotEmpty()) return ipv4
        if (strict) {
            throw UnknownHostException("IPv4-адрес для $hostname не найден")
        }
        return resolved
    }
}

object HttpClientFactory {
    fun createIpv4Client(
        baseClient: OkHttpClient,
        delegateDns: Dns = baseClient.dns,
        strictIpv4: Boolean = false
    ): OkHttpClient {
        return baseClient.newBuilder()
            .dns(Ipv4OnlyDns(delegate = delegateDns, strict = strictIpv4))
            .build()
    }
}
