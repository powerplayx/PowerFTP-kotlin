package com.powerftp.kotlin.core

import java.io.IOException
import java.util.Locale

/**
 * A saved FTP / FTPS site. The field names mirror the Windows PowerFTP profile so
 * exported site files can move between the desktop and mobile apps.
 */
data class SiteProfile(
    var id: String = "",
    var name: String = "",
    var host: String = "",
    var port: Int = 21,
    var protocol: String = "ftp",
    var username: String = "",
    var password: String = "",
    var remotePath: String = "/",
    var localPath: String = "",
    var passiveMode: Boolean = true,
    var trustInvalidCertificate: Boolean = false
) {
    val useTls: Boolean get() = protocol.equals("ftps", ignoreCase = true)
    val protocolLabel: String get() = if (useTls) "FTPS (TLS)" else "FTP"
    val userLabel: String get() = if (username.isBlank()) "anonymous" else username
    val endpointLabel: String get() = "$userLabel@$host:$port"
    fun cloneSite(): SiteProfile = copy()
}

data class MountedPlace(
    var name: String = "",
    var treeUri: String = ""
)

/** Interface scale choices, in percent of the normal size. */
val UI_SCALE_OPTIONS = listOf(80, 90, 100, 110, 120)
const val DEFAULT_UI_SCALE_PERCENT = 100

/** Theme choices. A blank stored theme means the device default should be used. */
val THEME_OPTIONS = listOf("blue", "dark", "light")
const val DEFAULT_MOBILE_THEME = "blue"
const val DEFAULT_TV_THEME = "dark"

const val PANE_MODE_LOCAL = "local"
const val PANE_MODE_BOTH = "both"
const val PANE_MODE_REMOTE = "remote"
val PANE_MODE_OPTIONS = listOf(PANE_MODE_LOCAL, PANE_MODE_BOTH, PANE_MODE_REMOTE)

fun paneModeDisplayName(mode: String): String = when (mode) {
    PANE_MODE_LOCAL -> "Local"
    PANE_MODE_REMOTE -> "Remote"
    else -> "Both"
}

fun themeDisplayName(theme: String): String = when (theme) {
    "blue" -> "Blue"
    "dark" -> "Dark"
    "light" -> "Light"
    else -> "Blue"
}

fun resolveInitialTheme(savedTheme: String, isTelevision: Boolean): String {
    if (savedTheme in THEME_OPTIONS) return savedTheme
    return if (isTelevision) DEFAULT_TV_THEME else DEFAULT_MOBILE_THEME
}

data class AppSettings(
    var theme: String = "",
    var uiScalePercent: Int = DEFAULT_UI_SCALE_PERCENT,
    var lastSiteId: String = "",
    var localPath: String = "",
    var paneMode: String = PANE_MODE_BOTH,
    var showHiddenFiles: Boolean = false,
    var localColumnWidths: String = "",
    var remoteColumnWidths: String = "",
    var serveRoot: String = "",
    var serveUsername: String = "",
    var servePassword: String = "",
    var servePort: Int = 2121,
    var serveUseTls: Boolean = true,
    var mountedPlaces: MutableList<MountedPlace> = mutableListOf()
) {
    fun copySettings(): AppSettings = copy(mountedPlaces = mountedPlaces.map { it.copy() }.toMutableList())
}

/** User-resized file-grid column widths, stored in dp. */
data class ColumnWidths(
    val name: Float = 160f,
    val extension: Float = 68f,
    val permission: Float = 74f,
    val owner: Float = 50f,
    val size: Float = 50f,
    val modified: Float = 70f
)

fun ColumnWidths.toStorageString(): String =
    listOf(name, extension, permission, owner, size, modified).joinToString(",")

fun parseColumnWidths(text: String?): ColumnWidths? {
    if (text.isNullOrBlank()) return null
    val values = text.split(',').map { it.trim().toFloatOrNull() ?: return null }
    if (values.size != 6 || values.any { !it.isFinite() || it <= 0f }) return null
    return ColumnWidths(values[0], values[1], values[2], values[3], values[4], values[5])
}

/** One row in a local or remote file pane. [modified] is epoch milliseconds, or 0 when unknown. */
data class FileEntry(
    val name: String,
    val isDirectory: Boolean,
    val size: Long = 0,
    val modified: Long = 0,
    val permission: String = "",
    val owner: String = "",
    val isHidden: Boolean = false
) {
    /** Extension shown in the File Extension column, without the leading dot, or empty for folders. */
    val fileExtension: String
        get() = if (isDirectory) "" else extractFileExtension(name)
}

/**
 * Mirrors the Windows app's extension extraction: no leading dot, no trailing
 * spaces/dots, and dotfiles such as ".bashrc" have no extension.
 */
fun extractFileExtension(name: String): String {
    if (name.isEmpty()) return ""
    val trimmed = name.trimEnd(' ', '.')
    val dot = trimmed.lastIndexOf('.')
    if (dot <= 0 || dot >= trimmed.length - 1) return ""
    return trimmed.substring(dot + 1).trim()
}

/**
 * Normalizes a Unix permission mode entered or stored by the user. Accepts three
 * or four octal digits (for example "755", "0755" or "1777") and returns the
 * canonical four-digit form used by SITE CHMOD and by the file browser.
 */
fun normalizeUnixMode(input: String): String? {
    val text = input.trim()
    if (text.length !in 3..4 || text.any { it !in '0'..'7' }) return null
    val value = text.toIntOrNull(8) ?: return null
    if (value !in 0..0xFFF) return null
    return String.format(Locale.US, "%04o", value)
}

/** A protocol error returned by a server (code 0 means a local/network failure). */
class FtpException(message: String, val code: Int = 0, cause: Throwable? = null) :
    IOException(message, cause)

/** Raised when a sites export file cannot be understood. */
class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

enum class SortField { NAME, EXTENSION, PERMISSION, OWNER, SIZE, MODIFIED }

data class SortOrder(val field: SortField = SortField.NAME, val ascending: Boolean = true)

/**
 * Case-insensitive name filter. A plain query (with no '*' or '?') is a substring match.
 * When the query contains '*' or '?', the whole name is matched as a wildcard pattern
 * ('*' matches any run of characters, '?' matches one character). As in PowerFTP for
 * Windows, `*.*` matches every name, including names without a dot.
 */
fun filterEntriesByName(entries: List<FileEntry>, query: String): List<FileEntry> {
    val needle = query.trim()
    if (needle.isEmpty()) return entries
    if (needle == "*" || needle == "*.*") return entries
    if (needle.none { it == '*' || it == '?' }) {
        return entries.filter { it.name.contains(needle, ignoreCase = true) }
    }
    val pattern = wildcardRegex(needle)
    return entries.filter { pattern.matches(it.name) }
}

private fun wildcardRegex(pattern: String): Regex {
    val regex = StringBuilder("^")
    for (c in pattern) {
        when (c) {
            '*' -> regex.append(".*")
            '?' -> regex.append('.')
            else -> {
                if (c in "\\.^$|()[]{}+") regex.append('\\')
                regex.append(c)
            }
        }
    }
    regex.append('$')
    return Regex(regex.toString(), RegexOption.IGNORE_CASE)
}

fun sortEntries(entries: List<FileEntry>, order: SortOrder): List<FileEntry> {
    val comparator = Comparator<FileEntry> { a, b ->
        val comparison = when (order.field) {
            SortField.NAME -> a.name.compareTo(b.name, ignoreCase = true)
            SortField.EXTENSION -> a.fileExtension.compareTo(b.fileExtension, ignoreCase = true)
            SortField.PERMISSION -> a.permission.compareTo(b.permission, ignoreCase = true)
            SortField.OWNER -> a.owner.compareTo(b.owner, ignoreCase = true)
            SortField.SIZE -> a.size.compareTo(b.size)
            SortField.MODIFIED -> a.modified.compareTo(b.modified)
        }
        if (comparison != 0) {
            if (order.ascending) comparison else -comparison
        } else {
            a.name.compareTo(b.name, ignoreCase = true)
        }
    }
    return entries.sortedWith(compareBy<FileEntry> { !it.isDirectory }.then(comparator))
}
