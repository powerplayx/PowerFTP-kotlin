package com.powerftp.kotlin.core

import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Connection details shared by a Serve receiver and another PowerFTP Kotlin device.
 * The password is intentionally part of the code so scanning is enough to connect.
 */
data class ReceiverInvite(
    val host: String,
    val port: Int,
    val useTls: Boolean,
    val username: String,
    val password: String,
    val remotePath: String = "/",
    val passiveMode: Boolean = true,
    val trustInvalidCertificate: Boolean = false
) {
    fun toSiteProfile(name: String): SiteProfile = SiteProfile(
        name = name,
        host = host,
        port = port,
        protocol = if (useTls) "ftps" else "ftp",
        username = username,
        password = password,
        remotePath = remotePath,
        passiveMode = passiveMode,
        trustInvalidCertificate = trustInvalidCertificate
    )
}

/** Builds and reads the QR payload used by Serve and the site scanner. */
object ReceiverLink {
    private const val PREFIX = "powerftp://receiver?"
    private const val VERSION = "1"

    fun encode(invite: ReceiverInvite): String {
        val pairs = listOf(
            "v" to VERSION,
            "host" to invite.host,
            "port" to invite.port.toString(),
            "tls" to if (invite.useTls) "1" else "0",
            "user" to invite.username,
            "pass" to invite.password,
            "path" to invite.remotePath,
            "passive" to if (invite.passiveMode) "1" else "0",
            "trust" to if (invite.trustInvalidCertificate) "1" else "0"
        )
        return PREFIX + pairs.joinToString("&") { (name, value) ->
            "$name=${URLEncoder.encode(value, Charsets.UTF_8.name())}"
        }
    }

    fun parse(raw: String): ReceiverInvite? {
        val text = raw.trim()
        if (!text.startsWith(PREFIX, ignoreCase = true)) return null
        val query = text.substring(PREFIX.length)
        if (query.isEmpty()) return null
        return try {
            val params = HashMap<String, String>()
            for (pair in query.split("&")) {
                if (pair.isEmpty()) continue
                val separator = pair.indexOf('=')
                if (separator <= 0) return null
                val name = URLDecoder.decode(pair.substring(0, separator), Charsets.UTF_8.name())
                val value = URLDecoder.decode(pair.substring(separator + 1), Charsets.UTF_8.name())
                params[name] = value
            }
            if (params["v"] != VERSION) return null
            val host = runCatching {
                FtpPaths.cleanHost(params["host"])
            }.getOrNull() ?: return null
            val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val useTls = when (params["tls"]) {
                "1" -> true
                "0" -> false
                else -> return null
            }
            val username = params["user"].orEmpty()
            val password = params["pass"] ?: return null
            if (username.isBlank() || password.isEmpty()) return null
            val remotePath = FtpPaths.normalizeRemoteDirectory(params["path"] ?: "/")
            val passiveMode = when (params["passive"] ?: "1") {
                "1" -> true
                "0" -> false
                else -> return null
            }
            val trustInvalidCertificate = when (params["trust"] ?: "0") {
                "1" -> true
                "0" -> false
                else -> return null
            }
            ReceiverInvite(
                host = host,
                port = port,
                useTls = useTls,
                username = username,
                password = password,
                remotePath = remotePath,
                passiveMode = passiveMode,
                trustInvalidCertificate = trustInvalidCertificate
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** The name automatically assigned to a site created from a receiver QR code. */
fun receiverSiteName(nowMillis: Long = System.currentTimeMillis()): String {
    val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    return "Receiver #${format.format(Date(nowMillis))}"
}
