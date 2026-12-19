package org.pbdrop.android.net

import java.net.Inet4Address
import java.net.NetworkInterface

/** A local IPv4 address with a guess at its network role. */
data class LocalAddress(val ip: String, val label: String)

/**
 * Enumerates usable IPv4 addresses and labels the likely role of each
 * interface (hotspot, Wi-Fi, Ethernet, other) so the UI can show the
 * address the e-reader should connect to.
 */
object LocalAddresses {

    /** Interfaces that can never host the e-reader connection. */
    private val skippedPrefixes =
        listOf("rmnet", "ccmni", "dummy", "rev", "bt-", "p2p", "veth", "docker", "lxc", "virbr", "tun", "tap")

    fun list(): List<LocalAddress> {
        val interfaces = try {
            NetworkInterface.getNetworkInterfaces()
        } catch (e: Exception) {
            null
        } ?: return emptyList()

        val result = ArrayList<LocalAddress>()
        val seen = HashSet<String>()
        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback) continue
            val name = iface.name.lowercase()
            if (skippedPrefixes.any { name.startsWith(it) }) continue
            val label = when {
                name.startsWith("ap") || name.startsWith("swlan") || name.contains("softap") -> "hotspot"
                name.startsWith("wlan") -> "Wi-Fi"
                name.startsWith("eth") -> "Ethernet"
                else -> "other"
            }
            for (addr in iface.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                    val ip = addr.hostAddress ?: continue
                    if (seen.add(ip)) result.add(LocalAddress(ip, label))
                }
            }
        }
        result.sortWith(compareBy({ labelOrder(it.label) }, { it.ip }))
        return result
    }

    private fun labelOrder(label: String): Int = when (label) {
        "hotspot" -> 0
        "Wi-Fi" -> 1
        "Ethernet" -> 2
        else -> 3
    }
}