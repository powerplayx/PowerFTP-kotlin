package com.powerftp.kotlin.core

import java.net.Inet4Address
import java.net.NetworkInterface

/** Finds usable IPv4 addresses to display in the Serve screen. */
object NetworkAddresses {
    private data class Candidate(val address: String, val score: Int, val order: Int)

    fun localIPv4Addresses(): List<String> {
        val candidates = ArrayList<Candidate>()
        try {
            var order = 0
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return listOf("127.0.0.1")
            for (adapter in interfaces) {
                try {
                    if (!adapter.isUp || adapter.isLoopback) continue
                    val name = adapter.name.lowercase()
                    val display = adapter.displayName.orEmpty().lowercase()
                    var score = 0
                    if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("wifi") ||
                        display.contains("wi-fi") || display.contains("ethernet")
                    ) {
                        score += 2
                    }
                    if (display.contains("virtual") || display.contains("vmware") || display.contains("vpn") ||
                        name.startsWith("tun") || name.startsWith("tap") || name.startsWith("ppp") ||
                        name.startsWith("rmnet") || name.startsWith("dummy") || name.startsWith("docker")
                    ) {
                        score -= 3
                    }
                    for (interfaceAddress in adapter.interfaceAddresses) {
                        val address = interfaceAddress.address
                        if (address !is Inet4Address) continue
                        if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isAnyLocalAddress) continue
                        val text = address.hostAddress ?: continue
                        var candidateScore = score
                        if (interfaceAddress.broadcast != null) candidateScore += 1
                        candidates.add(Candidate(text, candidateScore, order++))
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        candidates.sortWith(compareByDescending<Candidate> { it.score }.thenBy { it.order })
        val result = ArrayList<String>()
        for (candidate in candidates) {
            if (candidate.address !in result) result.add(candidate.address)
        }
        if (result.isEmpty()) result.add("127.0.0.1")
        return result
    }
}
