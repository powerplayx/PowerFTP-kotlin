package com.powerftp.kotlin.core

import java.io.File

/**
 * Validates the parameters used to start the built-in FTP / FTPS server.
 *
 * The Serve screen calls this before starting the foreground service, and the service
 * calls it again so an invalid intent can never start a listener that clients cannot use.
 */
object ServeValidation {
    /** Android apps are not granted the capability needed to bind ports below 1024. */
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535

    /**
     * Returns a user-facing problem with the Serve settings, or null when they are usable.
     * [minPort] lets callers enforce a stricter port range; it defaults to 1024.
     */
    fun validate(
        rootPath: String,
        username: String,
        password: String,
        port: Int,
        minPort: Int = MIN_PORT
    ): String? {
        val root = rootPath.trim()
        if (root.isEmpty()) return "Choose a receive folder."
        val folder = File(root)
        if (!folder.isAbsolute) {
            return "The receive folder must be an absolute path, for example /storage/emulated/0/Download/."
        }
        if (!folder.exists()) return "The receive folder does not exist: $root"
        if (!folder.isDirectory) return "The receive folder is not a folder: $root"
        if (!folder.canRead()) return "The receive folder cannot be read: $root"
        if (!folder.canWrite()) return "The receive folder cannot be written: $root"

        val user = username.trim()
        if (user.isEmpty()) return "A username is required."
        if (user.any { it.code < 32 }) return "The username cannot contain line breaks or control characters."
        if (password.isEmpty()) return "A password is required."
        if (password.any { it.code < 32 }) return "The password cannot contain line breaks or control characters."

        if (port !in 1..MAX_PORT) {
            return "The port must be a number between $minPort and $MAX_PORT."
        }
        if (port < minPort) {
            return "Choose a port between $minPort and $MAX_PORT. Ports below $minPort are reserved for system services."
        }
        return null
    }
}
