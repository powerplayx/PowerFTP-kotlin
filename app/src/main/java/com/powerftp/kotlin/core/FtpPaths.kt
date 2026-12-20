package com.powerftp.kotlin.core

/** Pure helpers for normalising FTP paths and local file names. */
object FtpPaths {
    fun normalizeRemoteDirectory(path: String?): String = normalizePath(path, true)

    fun normalizeRemoteFile(path: String?): String = normalizePath(path, false)

    private fun normalizePath(path: String?, directory: Boolean): String {
        if (path.isNullOrBlank()) return "/"
        val value = path.trim().replace('\\', '/')
        val parts = ArrayList<String>()
        for (raw in value.split('/')) {
            if (raw.isEmpty() || raw == ".") continue
            if (raw == "..") {
                if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                continue
            }
            parts.add(raw)
        }
        if (parts.isEmpty()) return "/"
        val builder = StringBuilder()
        for (part in parts) builder.append('/').append(part)
        if (directory) builder.append('/')
        return builder.toString()
    }

    fun isValidRemoteName(name: String?): Boolean {
        if (name.isNullOrEmpty()) return false
        if (name == "." || name == "..") return false
        if (name.any { it == '/' || it == '\\' || it == '\u0000' || it == '\r' || it == '\n' }) return false
        return true
    }

    /**
     * Returns a user-facing error when [path] is not usable as the Remote folder of a
     * site, or null when it is acceptable.
     *
     * The Remote folder names a folder in the server's FTP namespace, not a folder on
     * this device. Device storage paths such as /storage/emulated/0/ are a common
     * mistake because the Serve screen shows the receiver's local receive folder; on
     * the built-in Serve receiver that folder is the FTP root ("/").
     */
    fun remoteFolderInputError(path: String?): String? {
        val raw = path?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (raw.any { it.code < 32 }) {
            return "The remote folder contains invalid characters. Enter a folder on the FTP server, for example /."
        }
        val normalized = normalizeRemoteDirectory(raw).trimEnd('/').lowercase()
        if (!looksLikeLocalStoragePath(normalized)) return null
        return "Remote folder \"$raw\" is a path on this device, not on the FTP server. " +
            "The server's root is \"/\"; for PowerFTP Serve the receive folder is the server root. " +
            "Set Remote folder to \"/\" (or a folder inside it), or scan the receiver QR code to create the site automatically."
    }

    private fun looksLikeLocalStoragePath(path: String): Boolean {
        if (path == "/sdcard" || path.startsWith("/sdcard/")) return true
        if (path == "/storage/emulated" || path.startsWith("/storage/emulated/")) return true
        if (path == "/storage/self" || path.startsWith("/storage/self/")) return true
        if (path == "/mnt/sdcard" || path.startsWith("/mnt/sdcard/")) return true
        if (path == "/mnt/media_rw" || path.startsWith("/mnt/media_rw/")) return true
        if (path == "/data/media" || path.startsWith("/data/media/")) return true
        val volume = Regex("^/storage/([^/]+)").find(path)?.groupValues?.getOrNull(1)
        if (volume != null && Regex("^[0-9a-f]{4}-[0-9a-f]{4}$").matches(volume)) return true
        if (Regex("^/[a-z]:").containsMatchIn(path)) return true
        return false
    }

    fun combineRemotePath(directory: String?, name: String): String {
        if (!isValidRemoteName(name)) throw IllegalArgumentException("The item name is not valid for a remote path.")
        return normalizeRemoteDirectory(directory) + name
    }

    fun combineRemoteDirectory(directory: String?, name: String): String =
        combineRemotePath(directory, name) + "/"

    fun getParentRemoteDirectory(directory: String?): String {
        val normalized = normalizeRemoteDirectory(directory)
        if (normalized == "/") return "/"
        val trimmed = normalized.trimEnd('/')
        val slash = trimmed.lastIndexOf('/')
        if (slash <= 0) return "/"
        return trimmed.substring(0, slash + 1)
    }

    fun sanitizeLocalFileName(remoteName: String?): String {
        var name = if (remoteName.isNullOrEmpty()) "_" else remoteName
        val invalid = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
        val builder = StringBuilder(name.length)
        for (c in name) {
            if (c in invalid || c.code < 32) builder.append('_') else builder.append(c)
        }
        name = builder.toString().trimEnd(' ', '.')
        if (name.isEmpty() || name == "." || name == "..") name = "_"
        val upper = name.uppercase()
        val dot = upper.indexOf('.')
        val stem = if (dot >= 0) upper.substring(0, dot) else upper
        val reserved = setOf(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
        )
        if (stem in reserved) name = "_$name"
        if (name.length > 200) name = name.substring(0, 200)
        return name
    }

    /**
     * Returns the host in a form suitable for Socket.connect. Scheme prefixes, trailing
     * slashes, bracketed IPv6 wrappers and spaces are handled. Throws if the host is not
     * a host name or IP address.
     */
    fun cleanHost(host: String?): String {
        if (host.isNullOrBlank()) throw IllegalArgumentException("A server host name is required.")
        var value = host.trim()
        if (value.startsWith("ftp://", ignoreCase = true)) value = value.substring(6)
        if (value.startsWith("ftps://", ignoreCase = true)) value = value.substring(7)
        value = value.trimEnd('/')
        if (value.isEmpty() || value.any { it == '/' || it.isWhitespace() || it.code < 32 }) {
            throw IllegalArgumentException("The server host name is not valid. Enter a host name or IP address only.")
        }
        val colonCount = value.count { it == ':' }
        if (value.startsWith("[")) {
            if (!value.endsWith("]")) throw IllegalArgumentException("The IPv6 host address is not valid.")
            value = value.substring(1, value.length - 1)
        } else if (colonCount == 1) {
            // A single colon means host:port. The site has a dedicated port field.
            throw IllegalArgumentException("Enter the host name without a port and use the Port field instead.")
        } else if (colonCount > 1) {
            // Bare IPv6 address; valid without brackets.
        }
        if (value.isEmpty()) throw IllegalArgumentException("A server host name is required.")
        return value
    }
}
