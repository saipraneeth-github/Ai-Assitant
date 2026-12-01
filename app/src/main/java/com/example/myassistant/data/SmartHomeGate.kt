package com.example.myassistant.data

import java.net.URI

/**
 * Safety gate for an optional, user-configured Home Assistant integration (T-084). No integration
 * ships in v1; this pure validator encodes the preconditions the master prompt requires before any
 * smart-home control is wired: an explicit local URL **and** a long-lived access token, never an
 * AccessibilityService, and no cloud relay. It is unit-tested on the JVM.
 *
 * A non-local HTTPS host is allowed but flagged ([Ready.local] = false) so the UI can warn the owner
 * that requests would leave the LAN. Plain HTTP to a non-local host is rejected.
 */
object SmartHomeGate {
    sealed class Result {
        data class Ready(val baseUrl: String, val local: Boolean) : Result()
        data class Rejected(val reason: String) : Result()
    }

    fun validate(rawUrl: String, token: String): Result {
        val url = rawUrl.trim().trimEnd('/')
        if (url.isEmpty()) return Result.Rejected("Enter your Home Assistant URL.")
        val parsed = try {
            URI(url)
        } catch (e: Exception) {
            return Result.Rejected("That doesn't look like a valid URL.")
        }
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return Result.Rejected("Use an http:// or https:// address.")
        }
        val host = parsed.host?.lowercase() ?: return Result.Rejected("The URL needs a host name.")
        val cleanToken = token.trim()
        if (cleanToken.length < MIN_TOKEN_LENGTH) {
            return Result.Rejected("Paste a Home Assistant long-lived access token.")
        }
        val local = isLocalHost(host)
        if (scheme == "http" && !local) {
            return Result.Rejected("Use https:// for a non-local Home Assistant address.")
        }
        return Result.Ready(baseUrl = url, local = local)
    }

    /** True for loopback, RFC1918 LAN, mDNS `.local`/`.lan`, and link-local hosts. */
    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase().trim().removePrefix("[").removeSuffix("]")
        if (h == "localhost" || h == "127.0.0.1" || h == "::1" || h == "0.0.0.0") return true
        if (h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return true
        if (h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")) return true // IPv6 ULA/link-local
        val parts = h.split(".")
        if (parts.size == 4 && parts.all { it.toIntOrNull() != null }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            if (a == 10) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
            if (a == 169 && b == 254) return true // link-local
        }
        return false
    }

    private const val MIN_TOKEN_LENGTH = 20
}
