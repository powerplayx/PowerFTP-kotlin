package com.powerftp.kotlin.core

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Protects saved passwords. Android uses a Keystore-backed cipher; tests use a fake. */
interface SecretCipher {
    fun protect(plainText: String): String
    fun unprotect(protectedText: String): String
}

data class ImportResult(val sites: List<SiteProfile>, val skipped: Int)

/**
 * Stores saved sites and app preferences in sites.json / settings.json. The layout
 * follows the Windows PowerFTP files, with Android-specific additions for mounted
 * document trees. Passwords are encrypted before they touch disk; export includes
 * plain-text passwords only when the caller explicitly opts in.
 */
class SiteStorage(
    val dataDirectory: File,
    private val cipher: SecretCipher
) {
    val sitesFile: File = File(dataDirectory, "sites.json")
    val settingsFile: File = File(dataDirectory, "settings.json")
    var lastError: String = ""
        private set

    fun loadSites(): MutableList<SiteProfile> {
        lastError = ""
        val result = ArrayList<SiteProfile>()
        if (!sitesFile.isFile) return result
        try {
            val root = Json.parse(sitesFile.readText(StandardCharsets.UTF_8)).asJsonObject()
                ?: return result
            val rows = root["Sites"] as? List<*> ?: return result
            val ids = java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER)
            for (item in rows) {
                val stored = item.asJsonObject() ?: continue
                val host = stored.jsonString("Host").trim()
                if (host.isEmpty()) continue
                var id = stored.jsonString("Id")
                if (id.isBlank()) id = UUID.randomUUID().toString().replace("-", "")
                if (!ids.add(id)) id = UUID.randomUUID().toString().replace("-", "")
                val name = stored.jsonString("Name").ifBlank { host }
                val port = stored.jsonInt("Port", 21).let { if (it in 1..65535) it else 21 }
                val protocol = if (stored.jsonString("Protocol").equals("ftps", ignoreCase = true)) "ftps" else "ftp"
                var password = ""
                try {
                    password = cipher.unprotect(stored.jsonString("PasswordProtected"))
                } catch (_: Exception) {
                    password = ""
                }
                result.add(
                    SiteProfile(
                        id = id,
                        name = name,
                        host = host,
                        port = port,
                        protocol = protocol,
                        username = stored.jsonString("Username"),
                        password = password,
                        remotePath = stored.jsonString("RemotePath").ifBlank { "/" }.trim(),
                        localPath = stored.jsonString("LocalPath"),
                        passiveMode = stored.jsonBool("PassiveMode", true),
                        trustInvalidCertificate = stored.jsonBool("TrustInvalidCertificate", false)
                    )
                )
            }
        } catch (e: Exception) {
            lastError = "Could not read saved sites: ${e.message ?: e.javaClass.simpleName}"
            return ArrayList()
        }
        return result
    }

    fun saveSites(sites: List<SiteProfile>) {
        val rows = ArrayList<Map<String, Any?>>()
        for (site in sites) {
            val stored = LinkedHashMap<String, Any?>()
            stored["Id"] = site.id
            stored["Name"] = site.name
            stored["Host"] = site.host
            stored["Port"] = site.port
            stored["Protocol"] = if (site.useTls) "ftps" else "ftp"
            stored["Username"] = site.username
            stored["PasswordProtected"] = cipher.protect(site.password)
            stored["RemotePath"] = site.remotePath
            stored["LocalPath"] = site.localPath
            stored["PassiveMode"] = site.passiveMode
            stored["TrustInvalidCertificate"] = site.trustInvalidCertificate
            rows.add(stored)
        }
        val root = LinkedHashMap<String, Any?>()
        root["Version"] = 1
        root["Sites"] = rows
        writeAtomic(sitesFile, Json.stringify(root, true))
    }

    fun loadSettings(): AppSettings {
        lastError = ""
        val defaults = AppSettings()
        if (!settingsFile.isFile) return defaults
        try {
            val stored = Json.parse(settingsFile.readText(StandardCharsets.UTF_8)).asJsonObject()
                ?: return defaults
            val settings = AppSettings()
            val savedTheme = stored.jsonString("Theme").lowercase(Locale.ROOT)
            settings.theme = if (savedTheme in THEME_OPTIONS) savedTheme else ""
            settings.uiScalePercent = stored.jsonInt("UiScalePercent", DEFAULT_UI_SCALE_PERCENT)
                .takeIf { it in UI_SCALE_OPTIONS } ?: DEFAULT_UI_SCALE_PERCENT
            settings.lastSiteId = stored.jsonString("LastSiteId")
            settings.localPath = stored.jsonString("LocalPath")
            val storedPaneMode = stored.jsonString("PaneMode")
            settings.paneMode = when {
                storedPaneMode in PANE_MODE_OPTIONS -> storedPaneMode
                stored.jsonBool("ShowRemotePane", true) -> PANE_MODE_BOTH
                else -> PANE_MODE_LOCAL
            }
            settings.showHiddenFiles = stored.jsonBool("ShowHiddenFiles", false)
            settings.localColumnWidths = stored.jsonString("LocalColumnWidths")
            settings.remoteColumnWidths = stored.jsonString("RemoteColumnWidths")
            settings.serveRoot = stored.jsonString("ServeRoot")
            settings.serveUsername = stored.jsonString("ServeUsername")
            var password = ""
            try {
                password = cipher.unprotect(stored.jsonString("ServePasswordProtected"))
            } catch (_: Exception) {
                password = ""
            }
            settings.servePassword = password
            settings.servePort = stored.jsonInt("ServePort", 2121).let { if (it in 1..65535) it else 2121 }
            settings.serveUseTls = stored.jsonBool("ServeUseTls", true)
            val places = stored["MountedPlaces"] as? List<*>
            if (places != null) {
                for (place in places) {
                    val row = place.asJsonObject() ?: continue
                    val uri = row.jsonString("TreeUri")
                    if (uri.isNotBlank()) {
                        settings.mountedPlaces.add(MountedPlace(row.jsonString("Name").ifBlank { "Folder" }, uri))
                    }
                }
            }
            return settings
        } catch (e: Exception) {
            lastError = "Could not read settings: ${e.message ?: e.javaClass.simpleName}"
            return defaults
        }
    }

    fun saveSettings(settings: AppSettings) {
        val stored = LinkedHashMap<String, Any?>()
        stored["Theme"] = settings.theme
        stored["UiScalePercent"] = settings.uiScalePercent
        stored["LastSiteId"] = settings.lastSiteId
        stored["LocalPath"] = settings.localPath
        stored["PaneMode"] = settings.paneMode
        stored["ShowRemotePane"] = settings.paneMode != PANE_MODE_LOCAL
        stored["ShowHiddenFiles"] = settings.showHiddenFiles
        stored["LocalColumnWidths"] = settings.localColumnWidths
        stored["RemoteColumnWidths"] = settings.remoteColumnWidths
        stored["ServeRoot"] = settings.serveRoot
        stored["ServeUsername"] = settings.serveUsername
        stored["ServePasswordProtected"] = cipher.protect(settings.servePassword)
        stored["ServePort"] = settings.servePort
        stored["ServeUseTls"] = settings.serveUseTls
        stored["MountedPlaces"] = settings.mountedPlaces.map {
            linkedMapOf<String, Any?>("Name" to it.name, "TreeUri" to it.treeUri)
        }
        writeAtomic(settingsFile, Json.stringify(stored, true))
    }

    /** Builds the portable export format shared with the Windows app. */
    fun exportSitesJson(sites: List<SiteProfile>, includePasswords: Boolean): String {
        val rows = ArrayList<Map<String, Any?>>()
        for (site in sites) {
            val row = LinkedHashMap<String, Any?>()
            row["name"] = site.name
            row["host"] = site.host
            row["port"] = site.port
            row["protocol"] = if (site.useTls) "ftps" else "ftp"
            row["username"] = site.username
            if (includePasswords) row["password"] = site.password
            row["remotePath"] = site.remotePath.ifBlank { "/" }
            row["localPath"] = site.localPath
            row["passiveMode"] = site.passiveMode
            row["trustInvalidCertificate"] = site.trustInvalidCertificate
            rows.add(row)
        }
        val root = LinkedHashMap<String, Any?>()
        root["format"] = "PowerFTP-sites"
        root["version"] = 1
        root["application"] = "PowerFTP"
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        root["exportedAt"] = formatter.format(Date())
        root["includePasswords"] = includePasswords
        root["siteCount"] = sites.size
        root["sites"] = rows
        return Json.stringify(root, true)
    }

    @Throws(ImportException::class)
    fun importSitesJson(json: String): ImportResult {
        if (json.isBlank()) throw ImportException("The file is empty.")
        val parsed = try {
            Json.parse(json)
        } catch (e: Exception) {
            throw ImportException("The file is not valid JSON: ${e.message}", e)
        }
        val root = parsed.asJsonObject() ?: throw ImportException("The export file has an unexpected structure.")
        val sitesValue = root["sites"] ?: throw ImportException("The file does not contain a \"sites\" list.")
        val rows = sitesValue as? List<*> ?: throw ImportException("The \"sites\" field is not a list.")
        val format = root.jsonString("format")
        if (format.isNotEmpty() && !format.equals("PowerFTP-sites", ignoreCase = true)) {
            throw ImportException("This is not a PowerFTP sites export (format: $format).")
        }
        var skipped = 0
        val result = ArrayList<SiteProfile>()
        for (item in rows) {
            val row = item.asJsonObject()
            if (row == null) {
                skipped++
                continue
            }
            val host = row.jsonString("host").trim()
            if (host.isEmpty()) {
                skipped++
                continue
            }
            val name = row.jsonString("name").trim().ifBlank { host }
            val port = row.jsonInt("port", 21).let { if (it in 1..65535) it else 21 }
            val protocolText = row.jsonString("protocol", "ftp").trim().lowercase(Locale.US)
            val protocol = if (protocolText == "ftps" || protocolText == "ftpes" || protocolText == "tls") "ftps" else "ftp"
            result.add(
                SiteProfile(
                    id = UUID.randomUUID().toString().replace("-", ""),
                    name = name,
                    host = host,
                    port = port,
                    protocol = protocol,
                    username = row.jsonString("username"),
                    password = row.jsonString("password"),
                    remotePath = row.jsonString("remotePath").ifBlank { "/" },
                    localPath = row.jsonString("localPath"),
                    passiveMode = row.jsonBool("passiveMode", true),
                    trustInvalidCertificate = row.jsonBool("trustInvalidCertificate", false)
                )
            )
        }
        return ImportResult(result, skipped)
    }

    private fun writeAtomic(target: File, content: String) {
        val directory = target.parentFile
        if (directory != null) directory.mkdirs()
        val temp = File(directory, target.name + ".tmp-" + UUID.randomUUID())
        try {
            temp.writeText(content, StandardCharsets.UTF_8)
            if (target.exists() && !target.delete()) throw IOException("Could not replace ${target.name}.")
            if (!temp.renameTo(target)) throw IOException("Could not write ${target.name}.")
        } catch (e: Exception) {
            try { temp.delete() } catch (_: Exception) {}
            throw if (e is IOException) e else IOException(e.message, e)
        }
    }

    companion object {
        fun makeUniqueName(desired: String?, existingNames: Collection<String>): String {
            val baseName = desired?.trim().takeUnless { it.isNullOrEmpty() } ?: "Site"
            val existing = HashSet<String>()
            for (name in existingNames) existing.add(name.lowercase(Locale.US))
            if (baseName.lowercase(Locale.US) !in existing) return baseName
            for (i in 2 until 10000) {
                val candidate = "$baseName ($i)"
                if (candidate.lowercase(Locale.US) !in existing) return candidate
            }
            return "$baseName (${UUID.randomUUID().toString().take(6)})"
        }
    }
}
