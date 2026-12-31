package com.powerftp.kotlin.core

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Blocking FTP / explicit-FTPS client.
 *
 * One instance owns one control connection and performs listing, navigation and data
 * transfers over it. Operations are not meant to be called concurrently on the same
 * instance. [cancel] and [close] may be called from another thread to abort a blocked
 * operation by closing its sockets. The transfer queue reuses a client per worker for
 * consecutive jobs to the same site, while the browser UI keeps one client guarded by a
 * mutex.
 */
class FtpClient(private val site: SiteProfile) : Closeable {
    private data class Response(val code: Int, val message: String) {
        val isPositive: Boolean get() = code in 200..299
        val isPreliminary: Boolean get() = code in 100..199
    }

    private class Control(val socket: Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), 4096)
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8), 4096)
    }

    private inner class DataEndpoint(
        val passive: Boolean,
        val connectedSocket: Socket?,
        val listener: ServerSocket?,
        val host: String,
        val port: Int
    ) {
        fun close() {
            try { connectedSocket?.close() } catch (_: Exception) {}
            try { listener?.close() } catch (_: Exception) {}
        }
    }

    @Volatile private var closed = true
    @Volatile private var cancelled = false
    @Volatile private var control: Control? = null
    @Volatile private var controlSocket: Socket? = null
    @Volatile private var dataSocket: Socket? = null
    @Volatile private var activeDataListener: ServerSocket? = null
    private var sslContext: SSLContext? = null
    private var dataPrivate = false
    private var supportsMlsd = false
    private var supportsRest = false
    private val knownDirectories = HashSet<String>()
    /** Reused for every upload/download on this connection; small-file transfers avoid
     * allocating a fresh 256 KiB buffer for each file. */
    private val transferBuffer: ByteArray by lazy { ByteArray(BUFFER_SIZE) }

    val isConnected: Boolean
        get() = !closed && controlSocket?.isClosed == false

    /** Opens the control connection, optionally negotiates TLS and logs in. */
    fun open() {
        // Reconnect attempts reuse the client after the old control socket may have died.
        // Close any stale sockets before resetting the per-session protocol state.
        closeSocketsQuietly()
        resetState()
        try {
            doOpen()
        } catch (e: Exception) {
            closed = true
            closeSocketsQuietly()
            if (e is FtpException) throw e
            throw FtpException(describeException(e, site.trustInvalidCertificate), 0, e)
        }
    }

    private fun resetState() {
        closed = false
        cancelled = false
        dataPrivate = false
        supportsMlsd = false
        supportsRest = false
        sslContext = null
        control = null
        controlSocket = null
        dataSocket = null
        knownDirectories.clear()
        knownDirectories.add("/")
    }

    /** Forget remote-directory existence cached by an earlier queued job. */
    fun resetDirectoryCache() {
        knownDirectories.clear()
        knownDirectories.add("/")
    }

    private fun doOpen() {
        val host = FtpPaths.cleanHost(site.host)
        val port = if (site.port in 1..65535) site.port else 21
        val raw = Socket()
        raw.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        raw.tcpNoDelay = true
        raw.soTimeout = READ_TIMEOUT_MS
        controlSocket = raw
        var ctrl = Control(raw)
        control = ctrl
        var greeting = readResponse(ctrl)
        if (greeting.code == 120) greeting = readResponse(ctrl)
        if (greeting.code != 220) {
            throw FtpException("The server refused the connection: ${describeResponse(greeting)}", greeting.code)
        }

        if (site.useTls) {
            val auth = command("AUTH TLS")
            if (auth.code != 234 && auth.code != 334 && auth.code != 332) {
                throw FtpException("The server refused AUTH TLS: ${describeResponse(auth)}", auth.code)
            }
            sslContext = buildSslContext(site.trustInvalidCertificate)
            val ssl = wrapClientTls(raw, host, port, verifyHostname = true)
            ssl.soTimeout = READ_TIMEOUT_MS
            controlSocket = ssl
            ctrl = Control(ssl)
            control = ctrl
            val pbsz = command("PBSZ 0")
            if (!pbsz.isPositive) {
                throw FtpException("The server refused PBSZ 0: ${describeResponse(pbsz)}", pbsz.code)
            }
            val prot = command("PROT P")
            if (!prot.isPositive) {
                throw FtpException("The server refused PROT P: ${describeResponse(prot)}", prot.code)
            }
            dataPrivate = true
        }

        // Authenticate. Anonymous login uses the conventional anonymous@ password when
        // the site does not supply one.
        val user = if (site.username.isBlank()) "anonymous" else site.username.trim()
        val password = if (site.username.isBlank()) {
            if (site.password.isEmpty()) "anonymous@" else site.password
        } else {
            site.password
        }
        var login = command("USER $user")
        if (login.code == 331) login = command("PASS $password")
        if (!login.isPositive) throw FtpException("Login failed: ${describeResponse(login)}", login.code)

        // Optional commands. Failures here are harmless for older servers.
        runCatching { command("OPTS UTF8 ON") }
        val feat = runCatching { command("FEAT") }.getOrNull()
        supportsMlsd = feat?.message?.lineSequence()?.any { it.trim().startsWith("MLSD", ignoreCase = true) } == true
        val type = command("TYPE I")
        if (!type.isPositive) throw FtpException("The server refused binary mode: ${describeResponse(type)}", type.code)
        supportsRest = runCatching { command("REST 0").code == 350 }.getOrDefault(false)
    }

    override fun close() {
        if (closed) {
            closeSocketsQuietly()
            return
        }
        val current = control
        if (current != null) {
            try {
                current.writer.write("QUIT\r\n")
                current.writer.flush()
            } catch (_: Exception) {
            }
        }
        closed = true
        closeSocketsQuietly()
    }

    /** Aborts any blocked operation immediately by closing both control and data sockets. */
    fun cancel() {
        cancelled = true
        closed = true
        closeSocketsQuietly()
    }

    private fun closeSocketsQuietly() {
        try { dataSocket?.close() } catch (_: Exception) {}
        dataSocket = null
        try { activeDataListener?.close() } catch (_: Exception) {}
        activeDataListener = null
        try { controlSocket?.close() } catch (_: Exception) {}
        controlSocket = null
        control = null
    }

    fun list(remoteDirectory: String, includeHidden: Boolean = false): List<FileEntry> = guard {
        val normalized = FtpPaths.normalizeRemoteDirectory(remoteDirectory)
        validateRemotePath(normalized)
        val all = if (includeHidden) listHiddenInclusive(normalized) else listDefault(normalized)
        rememberDirectories(normalized, all)
        if (includeHidden) all else all.filter { !it.isHidden }
    }

    private fun listDefault(normalized: String): List<FileEntry> {
        if (supportsMlsd) {
            try {
                return ListingParser.parseMlsd(receiveText("MLSD $normalized"))
                    .filter { FtpPaths.isValidRemoteName(it.name) }
            } catch (e: FtpException) {
                // Fall back to LIST when the server advertises MLSD but cannot serve it.
                // Transport failures are not retried with another command.
                if (e.code !in 500..504 && e.code != 550) throw e
            }
        }
        return ListingParser.parse(receiveText("LIST $normalized"))
            .filter { FtpPaths.isValidRemoteName(it.name) }
    }

    /**
     * Merges the regular listing, a `LIST -a` listing and MLSD when available. Some
     * servers hide dotfiles from one command while exposing them through another; a
     * recursive delete must see every entry before it can remove a folder.
     */
    private fun listHiddenInclusive(normalized: String): List<FileEntry> {
        val merged = linkedMapOf<String, FileEntry>()
        var anySuccess = false
        var firstError: FtpException? = null

        fun tryAdd(block: () -> List<FileEntry>) {
            try {
                val entries = block().filter { FtpPaths.isValidRemoteName(it.name) }
                anySuccess = true
                for (entry in entries) merged.putIfAbsent(entry.name, entry)
            } catch (e: FtpException) {
                if (firstError == null) firstError = e
            }
        }

        if (supportsMlsd) {
            tryAdd { ListingParser.parseMlsd(receiveText("MLSD $normalized")) }
        }
        tryAdd { ListingParser.parse(receiveText("LIST $normalized")) }
        tryAdd { ListingParser.parse(receiveText("LIST -a $normalized")) }
        if (!anySuccess) throw firstError ?: FtpException("Could not list the remote folder.")
        return merged.values.toList()
    }

    private fun rememberDirectories(normalized: String, entries: List<FileEntry>) {
        knownDirectories.add(normalized)
        for (entry in entries) {
            if (entry.isDirectory) {
                try {
                    knownDirectories.add(FtpPaths.combineRemoteDirectory(normalized, entry.name))
                } catch (_: Exception) {
                }
            }
        }
    }

    fun makeDirectory(remoteDirectory: String) {
        guard {
            val normalized = FtpPaths.normalizeRemoteDirectory(remoteDirectory)
            validateRemotePath(normalized)
            val response = command("MKD $normalized")
            if (!response.isPositive) {
                throw FtpException("Could not create remote folder: ${describeResponse(response)}", response.code)
            }
            knownDirectories.add(normalized)
        }
    }

    fun removeDirectory(remoteDirectory: String) {
        guard {
            val normalized = FtpPaths.normalizeRemoteDirectory(remoteDirectory)
            validateRemotePath(normalized)
            val response = command("RMD $normalized")
            if (!response.isPositive) {
                throw FtpException("Could not remove remote folder: ${describeResponse(response)}", response.code)
            }
            val iterator = knownDirectories.iterator()
            while (iterator.hasNext()) {
                val known = iterator.next()
                if (known == "/") continue
                if (known == normalized || known.startsWith(normalized)) iterator.remove()
            }
        }
    }

    fun deleteFile(remoteFilePath: String) {
        guard {
            val normalized = FtpPaths.normalizeRemoteFile(remoteFilePath)
            validateRemotePath(normalized)
            val response = command("DELE $normalized")
            if (!response.isPositive) {
                throw FtpException("Could not delete remote file: ${describeResponse(response)}", response.code)
            }
        }
    }

    fun rename(remoteDirectory: String, oldName: String, newName: String) {
        guard {
            if (!FtpPaths.isValidRemoteName(oldName)) throw IllegalArgumentException("The current name is not a valid file name.")
            if (!FtpPaths.isValidRemoteName(newName)) throw IllegalArgumentException("The new name is not a valid file name.")
            val oldPath = FtpPaths.combineRemotePath(remoteDirectory, oldName)
            val newPath = FtpPaths.combineRemotePath(remoteDirectory, newName)
            validateRemotePath(oldPath)
            validateRemotePath(newPath)
            val first = command("RNFR $oldPath")
            if (first.code != 350) throw FtpException("Could not rename: ${describeResponse(first)}", first.code)
            val second = command("RNTO $newPath")
            if (!second.isPositive) throw FtpException("Could not rename: ${describeResponse(second)}", second.code)
        }
    }

    /**
     * Sets a Unix permission mode on one remote file or folder with SITE CHMOD.
     * [mode] accepts three or four octal digits ("755", "0755") and is sent in
     * its canonical four-digit form. Throws [FtpException] when the server
     * rejects the command.
     */
    fun setPermission(remotePath: String, mode: String) {
        guard {
            val normalizedMode = normalizeUnixMode(mode)
                ?: throw FtpException("Enter a permission mode using three or four octal digits, for example 755 or 0755.")
            val normalizedPath = remotePath.trim().let { path ->
                if (path.length > 1) path.trimEnd('/') else path
            }
            if (normalizedPath.isEmpty()) throw FtpException("Select a remote item before setting permissions.")
            validateRemotePath(normalizedPath)
            val response = command("SITE CHMOD $normalizedMode $normalizedPath")
            if (!response.isPositive) {
                throw FtpException(
                    "Could not set permissions on $normalizedPath: ${describeResponse(response)}",
                    response.code
                )
            }
        }
    }

    /**
     * Recursively sets permissions on a remote folder and every entry below it.
     * Individual failures are returned instead of aborting the rest of the tree.
     * The folder itself is changed after its contents.
     */
    fun setPermissionsRecursive(
        remoteDirectory: String,
        mode: String,
        currentItem: (String) -> Unit = {}
    ): List<String> {
        val normalizedMode = normalizeUnixMode(mode)
            ?: throw FtpException("Enter a permission mode using three or four octal digits, for example 755 or 0755.")
        val failures = ArrayList<String>()
        guard {
            setFolderPermissionsRecursive(
                FtpPaths.normalizeRemoteDirectory(remoteDirectory),
                normalizedMode,
                currentItem,
                0,
                failures
            )
        }
        return failures
    }

    private fun setFolderPermissionsRecursive(
        remoteDirectory: String,
        mode: String,
        currentItem: (String) -> Unit,
        depth: Int,
        failures: MutableList<String>
    ) {
        if (depth > MAX_TREE_DEPTH) {
            failures.add("$remoteDirectory - The remote folder tree is too deep to change permissions safely.")
            return
        }
        val entries = try {
            list(remoteDirectory, includeHidden = true)
        } catch (e: Exception) {
            if (cancelled) throw e
            failures.add("$remoteDirectory - ${describeFailure(e)}")
            return
        }
        for (entry in entries) {
            if (cancelled) throw FtpException("The operation was canceled.")
            if (!FtpPaths.isValidRemoteName(entry.name)) {
                failures.add("$remoteDirectory - The server returned an entry with an invalid name: ${entry.name}")
                continue
            }
            val entryPath = if (entry.isDirectory) {
                FtpPaths.combineRemoteDirectory(remoteDirectory, entry.name)
            } else {
                FtpPaths.combineRemotePath(remoteDirectory, entry.name)
            }
            currentItem(entry.name)
            if (entry.isDirectory) {
                setFolderPermissionsRecursive(entryPath, mode, currentItem, depth + 1, failures)
            }
            try {
                setPermission(entryPath, mode)
            } catch (e: Exception) {
                if (cancelled) throw e
                failures.add("$entryPath - ${describeFailure(e)}")
            }
        }
        try {
            setPermission(remoteDirectory, mode)
        } catch (e: Exception) {
            if (cancelled) throw e
            failures.add("$remoteDirectory - ${describeFailure(e)}")
        }
    }

    /** Creates every missing folder in [remoteDirectory], ignoring folders that already exist. */
    fun ensureDirectory(remoteDirectory: String) {
        guard {
            val normalized = FtpPaths.normalizeRemoteDirectory(remoteDirectory)
            validateRemotePath(normalized)
            knownDirectories.add("/")
            if (knownDirectories.contains(normalized)) return@guard
            var current = "/"
            val segments = normalized.trim('/').split('/').filter { it.isNotEmpty() }
            for (segment in segments) {
                if (!FtpPaths.isValidRemoteName(segment)) throw IllegalArgumentException("The item name is not valid for a remote path.")
                current = "$current$segment/"
                if (knownDirectories.contains(current)) continue
                val made = command("MKD $current")
                if (!made.isPositive) {
                    // It may already exist on the server. Confirm by listing it.
                    try {
                        list(current)
                    } catch (e: FtpException) {
                        throw FtpException("Could not create remote folder $current: ${describeResponse(made)}", made.code)
                    }
                }
                knownDirectories.add(current)
            }
            knownDirectories.add(normalized)
        }
    }

    fun uploadFile(
        source: LocalFs,
        sourceName: String,
        remoteFilePath: String,
        progress: (Long) -> Unit = {}
    ) {
        guard {
            val normalized = FtpPaths.normalizeRemoteFile(remoteFilePath)
            validateRemotePath(normalized)
            acquireTransferSlot()
            try {
                val sourceEntry = try { source.statEntry(sourceName) } catch (_: Exception) { null }
                if (!supportsRest || sourceEntry == null) {
                    source.openInput(sourceName).use { input ->
                        sendData("STOR $normalized") { output ->
                            copyStream(input, output, progress)
                        }
                    }
                    return@guard
                }
                val partPath = uploadPartPath(normalized, sourceEntry.size, sourceEntry.modified)
                val existingPartSize = fileSize(partPath)
                val offset = if (existingPartSize != null &&
                    existingPartSize >= 0 && existingPartSize <= sourceEntry.size
                ) existingPartSize else 0L
                if (existingPartSize == null || existingPartSize != sourceEntry.size) {
                    sendData("STOR $partPath", restOffset = offset) { output, effectiveOffset ->
                        if (effectiveOffset > 0) progress(effectiveOffset)
                        source.openInput(sourceName).use { input ->
                            skipFully(input, effectiveOffset)
                            copyStream(input, output, progress)
                        }
                    }
                } else if (existingPartSize > 0) {
                    // The interrupted attempt saved every byte but did not get to rename
                    // the part. Finish without transferring the payload again.
                    progress(existingPartSize)
                }
                // A server may acknowledge the data connection before all bytes exist.
                // Do not replace the destination unless the complete part is visible.
                val uploadedSize = fileSize(partPath)
                if (uploadedSize != null && uploadedSize != sourceEntry.size) {
                    throw FtpException(
                        "Upload incomplete: expected ${sourceEntry.size} bytes but stored $uploadedSize bytes. Retry to resume."
                    )
                }
                replaceRemoteFileWithPart(partPath, normalized)
            } finally {
                transferGate.release()
            }
        }
    }

    fun downloadFile(
        remoteFilePath: String,
        target: LocalFs,
        localName: String,
        progress: (Long) -> Unit = {}
    ) {
        guard {
            val normalized = FtpPaths.normalizeRemoteFile(remoteFilePath)
            validateRemotePath(normalized)
            acquireTransferSlot()
            var handle: LocalWriteHandle? = null
            var committed = false
            try {
                val remoteSize = if (supportsRest) fileSize(normalized) else null
                val partialSize = if (target.supportsResumableDownloads) {
                    target.partialDownloadSize(localName)
                } else {
                    0L
                }
                val wantedOffset = if (partialSize > 0 &&
                    (remoteSize == null || partialSize <= remoteSize)
                ) partialSize else 0L
                val resumeOffset = if (target.supportsResumableDownloads) {
                    target.resumableDownloadOffset(localName, wantedOffset)
                } else {
                    0L
                }
                var written = 0L
                receiveData("RETR $normalized", restOffset = resumeOffset) { input, effectiveOffset ->
                    if (effectiveOffset > 0) progress(effectiveOffset)
                    val opened = target.openDownloadWrite(localName, effectiveOffset)
                    handle = opened
                    if (effectiveOffset > 0 && opened.startOffset != effectiveOffset) {
                        throw FtpException("The local partial file changed before the download could resume.")
                    }
                    val copied = copyStream(input, opened.output, progress)
                    written = opened.startOffset + copied
                }
                if (remoteSize != null && written != remoteSize) {
                    throw FtpException(
                        "Download incomplete: expected $remoteSize bytes but received $written bytes. Retry to resume."
                    )
                }
                handle?.commit()
                committed = true
            } finally {
                if (!committed) {
                    try { handle?.preserve() } catch (_: Exception) {}
                }
                transferGate.release()
            }
        }
    }

    /** Queries SIZE for a remote file. Returns null when the server cannot report it. */
    fun fileSize(remoteFilePath: String): Long? = guard {
        val normalized = FtpPaths.normalizeRemoteFile(remoteFilePath)
        validateRemotePath(normalized)
        val response = command("SIZE $normalized")
        when {
            response.code == 213 -> response.message.trim().substringBefore(' ').toLongOrNull()
            response.code in 500..504 || response.code == 550 -> null
            else -> throw FtpException("Could not get remote file size: ${describeResponse(response)}", response.code)
        }
    }

    /**
     * Moves a completed part over the destination. Most servers reject RNTO when the
     * destination exists, so retry once after removing the old file.
     */
    private fun replaceRemoteFileWithPart(partPath: String, destinationPath: String) {
        var first = command("RNFR $partPath")
        if (first.code != 350) {
            throw FtpException("Could not finalize uploaded file: ${describeResponse(first)}", first.code)
        }
        var second = command("RNTO $destinationPath")
        if (!second.isPositive) {
            try {
                deleteFile(destinationPath)
            } catch (e: FtpException) {
                // A missing destination is expected when the first RNTO failed for
                // another reason; the retry below reports any real problem.
                if (e.code != 550) throw e
            }
            first = command("RNFR $partPath")
            if (first.code != 350) {
                throw FtpException("Could not finalize uploaded file: ${describeResponse(first)}", first.code)
            }
            second = command("RNTO $destinationPath")
        }
        if (!second.isPositive) {
            throw FtpException("Could not finalize uploaded file: ${describeResponse(second)}", second.code)
        }
    }

    fun uploadDirectory(
        sourceDirectory: LocalFs,
        remoteDirectory: String,
        progress: (Long) -> Unit = {},
        currentItem: (String) -> Unit = {}
    ) {
        guard {
            uploadFolderRecursive(
                sourceDirectory,
                FtpPaths.normalizeRemoteDirectory(remoteDirectory),
                progress,
                currentItem,
                0
            )
        }
    }

    private fun uploadFolderRecursive(
        sourceDirectory: LocalFs,
        remoteDirectory: String,
        progress: (Long) -> Unit,
        currentItem: (String) -> Unit,
        depth: Int
    ) {
        if (depth > MAX_TREE_DEPTH) throw IOException("The local folder tree is too deep to upload safely.")
        ensureDirectory(remoteDirectory)
        val entries = sourceDirectory.listEntries()
        val files = entries.filter { !it.isDirectory }.sortedBy { it.name.lowercase() }
        val folders = entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        for (entry in files) {
            if (!FtpPaths.isValidRemoteName(entry.name)) continue
            currentItem(entry.name)
            uploadFile(sourceDirectory, entry.name, FtpPaths.combineRemotePath(remoteDirectory, entry.name), progress)
        }
        for (entry in folders) {
            if (!FtpPaths.isValidRemoteName(entry.name)) continue
            val child = try {
                sourceDirectory.childDirectory(entry.name)
            } catch (_: IOException) {
                // Symlinks and unreadable folders are skipped, matching the desktop app.
                continue
            }
            uploadFolderRecursive(
                child,
                FtpPaths.combineRemoteDirectory(remoteDirectory, entry.name),
                progress,
                currentItem,
                depth + 1
            )
        }
    }

    fun downloadDirectory(
        remoteDirectory: String,
        targetDirectory: LocalFs,
        progress: (Long) -> Unit = {},
        currentItem: (String) -> Unit = {}
    ) {
        guard {
            downloadFolderRecursive(
                FtpPaths.normalizeRemoteDirectory(remoteDirectory),
                targetDirectory,
                progress,
                currentItem,
                0
            )
        }
    }

    private fun downloadFolderRecursive(
        remoteDirectory: String,
        targetDirectory: LocalFs,
        progress: (Long) -> Unit,
        currentItem: (String) -> Unit,
        depth: Int
    ) {
        if (depth > MAX_TREE_DEPTH) throw IOException("The remote folder tree is too deep to download safely.")
        val entries = list(remoteDirectory, includeHidden = true)
        val ordered = entries.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
        for (entry in ordered) {
            if (!FtpPaths.isValidRemoteName(entry.name)) continue
            val safeName = FtpPaths.sanitizeLocalFileName(entry.name)
            if (entry.isDirectory) {
                val child = try {
                    targetDirectory.childDirectory(safeName)
                } catch (_: IOException) {
                    targetDirectory.createDirectory(safeName)
                    targetDirectory.childDirectory(safeName)
                }
                downloadFolderRecursive(
                    FtpPaths.combineRemoteDirectory(remoteDirectory, entry.name),
                    child,
                    progress,
                    currentItem,
                    depth + 1
                )
            } else {
                currentItem(entry.name)
                downloadFile(
                    FtpPaths.combineRemotePath(remoteDirectory, entry.name),
                    targetDirectory,
                    safeName,
                    progress
                )
            }
        }
    }

    /**
     * Deletes a remote folder and everything below it. Failures are returned instead of
     * aborting the whole operation, and hidden content is included while enumerating.
     */
    fun deleteRemoteDirectoryRecursive(
        remoteDirectory: String,
        currentItem: (String) -> Unit = {}
    ): List<String> {
        val failures = ArrayList<String>()
        guard {
            deleteRemoteFolderRecursive(
                FtpPaths.normalizeRemoteDirectory(remoteDirectory),
                currentItem,
                0,
                failures
            )
        }
        return failures
    }

    private fun deleteRemoteFolderRecursive(
        remoteDirectory: String,
        currentItem: (String) -> Unit,
        depth: Int,
        failures: MutableList<String>
    ) {
        if (depth > MAX_TREE_DEPTH) {
            failures.add("$remoteDirectory - The remote folder tree is too deep to delete safely.")
            return
        }
        val entries = try {
            list(remoteDirectory, includeHidden = true)
        } catch (e: Exception) {
            if (cancelled) throw e
            failures.add("$remoteDirectory - ${describeFailure(e)}")
            return
        }
        var contentsDeleted = true
        for (entry in entries) {
            if (cancelled) throw FtpException("The operation was canceled.")
            if (!FtpPaths.isValidRemoteName(entry.name)) {
                failures.add("$remoteDirectory - The server returned an entry with an invalid name: ${entry.name}")
                contentsDeleted = false
                continue
            }
            val entryPath = if (entry.isDirectory) {
                FtpPaths.combineRemoteDirectory(remoteDirectory, entry.name)
            } else {
                FtpPaths.combineRemotePath(remoteDirectory, entry.name)
            }
            try {
                if (entry.isDirectory) {
                    val before = failures.size
                    deleteRemoteFolderRecursive(entryPath, currentItem, depth + 1, failures)
                    if (failures.size > before) contentsDeleted = false
                } else {
                    currentItem(entry.name)
                    deleteFile(entryPath)
                }
            } catch (e: Exception) {
                if (cancelled) throw e
                failures.add("$entryPath - ${describeFailure(e)}")
                contentsDeleted = false
            }
        }
        if (!contentsDeleted) return
        try {
            removeDirectory(remoteDirectory)
        } catch (e: Exception) {
            if (cancelled) throw e
            failures.add("$remoteDirectory - ${describeFailure(e)}")
        }
    }

    private fun describeFailure(error: Exception): String =
        error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName

    // ---------------------------------------------------------------------------------
    // Data connection plumbing
    // ---------------------------------------------------------------------------------

    private fun prepareDataEndpoint(): DataEndpoint {
        return if (site.passiveMode) preparePassiveEndpoint() else prepareActiveEndpoint()
    }

    private fun preparePassiveEndpoint(): DataEndpoint {
        var lastError: FtpException? = null
        var lastResponse: Response? = null

        fun connect(host: String, port: Int): DataEndpoint? {
            return try {
                connectPassive(host, port)
            } catch (e: Exception) {
                if (cancelled) throw FtpException("The operation was canceled.", 0, e)
                lastError = passiveConnectError(e, host, port)
                null
            }
        }

        fun tryPassive(): DataEndpoint? {
            val pasv = command("PASV")
            lastResponse = pasv
            if (pasv.code != 227) return null
            val match = Regex("""\((\d+),(\d+),(\d+),(\d+),(\d+),(\d+)\)""").find(pasv.message)
            if (match != null) {
                val parts = match.groupValues.drop(1).mapNotNull { it.toIntOrNull() }
                if (parts.size == 6 && parts.all { it in 0..255 }) {
                    val port = parts[4] * 256 + parts[5]
                    if (port in 1..65535) {
                        var host = "${parts[0]}.${parts[1]}.${parts[2]}.${parts[3]}"
                        val controlHost = controlSocket?.inetAddress?.hostAddress ?: ""
                        if (host == "0.0.0.0") host = controlHost
                        if ((host.startsWith("127.") || host == "localhost") && !controlHost.startsWith("127.") &&
                            controlHost != "localhost"
                        ) {
                            // A NATed server may report a loopback address; the control
                            // connection's peer is the only reachable address then.
                            host = controlHost
                        }
                        return connect(host, port)
                    }
                }
            }
            return null
        }

        fun tryExtendedPassive(): DataEndpoint? {
            val epsv = command("EPSV")
            lastResponse = epsv
            if (epsv.code != 229) return null
            val port = Regex("""\(\|\|\|(\d+)\|\)""").find(epsv.message)?.groupValues?.get(1)?.toIntOrNull()
            if (port == null || port !in 1..65535) return null
            // EPSV carries no address of its own: use the peer that already carries
            // the authenticated control connection.
            val host = controlSocket?.inetAddress?.hostAddress ?: return null
            return connect(host, port)
        }

        // Keep the long-standing PASV path first. Some servers and firewalls drop
        // only occasional passive handshakes, so retry with a fresh EPSV listener
        // instead of failing an entire folder transfer on one dropped connection.
        tryPassive()?.let { return it }
        for (attempt in 1..PASSIVE_RETRY_ROUNDS) {
            if (cancelled) throw FtpException("The operation was canceled.")
            tryExtendedPassive()?.let { return it }
            if (cancelled) throw FtpException("The operation was canceled.")
            tryPassive()?.let { return it }
            if (attempt < PASSIVE_RETRY_ROUNDS) {
                if (cancelled) throw FtpException("The operation was canceled.")
                try {
                    Thread.sleep(250L * attempt)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw FtpException("The operation was canceled.", 0, e)
                }
            }
        }
        if (lastError != null) throw lastError
        val response = lastResponse
            ?: throw FtpException("Could not enter passive mode: the server returned no reply.")
        throw FtpException("Could not enter passive mode: ${describeResponse(response)}", response.code)
    }

    private fun passiveConnectError(error: Exception, host: String, port: Int): FtpException {
        val detail = error.message?.trim()?.takeIf { it.isNotEmpty() }
            ?: describeException(error, site.trustInvalidCertificate)
        return FtpException("Could not open a passive data connection: $detail ($host:$port)", 0, error)
    }

    private fun connectPassive(host: String, port: Int): DataEndpoint {
        val socket = Socket()
        try {
            runCatching {
                socket.sendBufferSize = DATA_SOCKET_BUFFER_SIZE
                socket.receiveBufferSize = DATA_SOCKET_BUFFER_SIZE
            }
            socket.connect(InetSocketAddress(host, port), DATA_CONNECT_TIMEOUT_MS)
            socket.tcpNoDelay = true
            socket.soTimeout = DATA_READ_TIMEOUT_MS
            dataSocket = socket
        } catch (e: Exception) {
            try { socket.close() } catch (_: Exception) {}
            throw e
        }
        return DataEndpoint(true, socket, null, host, port)
    }

    private fun prepareActiveEndpoint(): DataEndpoint {
        val local = controlSocket?.localAddress ?: throw FtpException("The control connection is not open.")
        val listener = ServerSocket()
        try {
            listener.reuseAddress = true
            listener.bind(InetSocketAddress(local, 0), 1)
            listener.soTimeout = DATA_READ_TIMEOUT_MS
            val port = listener.localPort
            val response = if (local is Inet4Address) {
                val a = local.address
                command("PORT ${a[0].toInt() and 0xff},${a[1].toInt() and 0xff},${a[2].toInt() and 0xff},${a[3].toInt() and 0xff},${port / 256},${port % 256}")
            } else {
                command("EPRT |2|${local.hostAddress}|$port|")
            }
            if (!response.isPositive) {
                try { listener.close() } catch (_: Exception) {}
                throw FtpException("The server refused active mode: ${describeResponse(response)}", response.code)
            }
            activeDataListener = listener
            return DataEndpoint(false, null, listener, local.hostAddress ?: "", port)
        } catch (e: Exception) {
            try { listener.close() } catch (_: Exception) {}
            throw e
        }
    }

    private fun acquireDataSocket(endpoint: DataEndpoint): Socket {
        val socket = if (endpoint.passive) {
            endpoint.connectedSocket ?: throw FtpException("The passive data connection was not opened.")
        } else {
            val listener = endpoint.listener ?: throw FtpException("The active data listener was not opened.")
            try {
                listener.accept()
            } finally {
                try { listener.close() } catch (_: Exception) {}
                if (activeDataListener === listener) activeDataListener = null
            }
        }
        if (!endpoint.passive) {
            runCatching {
                socket.sendBufferSize = DATA_SOCKET_BUFFER_SIZE
                socket.receiveBufferSize = DATA_SOCKET_BUFFER_SIZE
            }
        }
        socket.tcpNoDelay = true
        socket.soTimeout = DATA_READ_TIMEOUT_MS
        dataSocket = socket
        return maybeWrapDataSocket(socket, endpoint)
    }

    private fun maybeWrapDataSocket(socket: Socket, endpoint: DataEndpoint): Socket {
        if (!dataPrivate) return socket
        val context = sslContext ?: throw FtpException("TLS was not initialized.")
        val ssl = context.socketFactory.createSocket(socket, endpoint.host, endpoint.port, true) as SSLSocket
        ssl.useClientMode = true
        ssl.soTimeout = DATA_READ_TIMEOUT_MS
        ssl.startHandshake()
        return ssl
    }

    private fun receiveData(commandText: String, consume: (InputStream) -> Unit) =
        receiveData(commandText, 0L) { input, _ -> consume(input) }

    private fun receiveData(
        commandText: String,
        restOffset: Long,
        consume: (InputStream, Long) -> Unit
    ) {
        val endpoint = prepareDataEndpoint()
        var stream: InputStream? = null
        var socket: Socket? = null
        try {
            var effectiveOffset = restOffset
            if (effectiveOffset > 0) {
                val marker = command("REST $effectiveOffset")
                if (marker.code != 350) effectiveOffset = 0L
            }
            sendCommand(commandText)
            val response = readResponse()
            if (!response.isPreliminary) throw FtpException("Transfer failed: ${describeResponse(response)}", response.code)
            socket = acquireDataSocket(endpoint)
            stream = socket.getInputStream()
            consume(stream, effectiveOffset)
            try { stream.close() } catch (_: Exception) {}
            stream = null
            try { socket.close() } catch (_: Exception) {}
            socket = null
            dataSocket = null
            val done = readResponse()
            if (done.code != 226 && done.code != 250) {
                throw FtpException("Transfer failed: ${describeResponse(done)}", done.code)
            }
        } finally {
            try { stream?.close() } catch (_: Exception) {}
            try { socket?.close() } catch (_: Exception) {}
            endpoint.close()
            dataSocket = null
        }
    }

    private fun sendData(commandText: String, produce: (OutputStream) -> Unit) =
        sendData(commandText, 0L) { output, _ -> produce(output) }

    private fun sendData(
        commandText: String,
        restOffset: Long,
        produce: (OutputStream, Long) -> Unit
    ) {
        val endpoint = prepareDataEndpoint()
        var socket: Socket? = null
        try {
            var effectiveOffset = restOffset
            if (effectiveOffset > 0) {
                val marker = command("REST $effectiveOffset")
                if (marker.code != 350) effectiveOffset = 0L
            }
            sendCommand(commandText)
            val response = readResponse()
            if (!response.isPreliminary) throw FtpException("Transfer failed: ${describeResponse(response)}", response.code)
            socket = acquireDataSocket(endpoint)
            val output = socket.getOutputStream()
            produce(output, effectiveOffset)
            output.flush()
            // Closing the socket (not just the stream) sends EOF and the TLS close_notify.
            try { socket.close() } catch (_: Exception) {}
            socket = null
            dataSocket = null
            val done = readResponse()
            if (done.code != 226 && done.code != 250) {
                throw FtpException("Transfer failed: ${describeResponse(done)}", done.code)
            }
        } finally {
            try { socket?.close() } catch (_: Exception) {}
            endpoint.close()
            dataSocket = null
        }
    }

    private fun receiveText(commandText: String): String {
        val bytes = ByteArrayOutputStream()
        receiveData(commandText) { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                if (bytes.size() + read > MAX_LISTING_BYTES) {
                    throw IOException("The directory listing is too large.")
                }
                bytes.write(buffer, 0, read)
            }
        }
        val data = bytes.toByteArray()
        val utf8 = String(data, Charsets.UTF_8)
        // Some older servers ignore OPTS UTF8 and send Latin-1. Fall back when the
        // UTF-8 decode clearly contains invalid byte sequences.
        return if (utf8.contains('\uFFFD')) String(data, Charsets.ISO_8859_1) else utf8
    }

    private fun copyStream(input: InputStream, output: OutputStream, progress: (Long) -> Unit): Long {
        val buffer = transferBuffer
        var total = 0L
        while (true) {
            if (cancelled) throw FtpException("The operation was canceled.")
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            total += read
            progress(read.toLong())
        }
        output.flush()
        return total
    }

    private fun skipFully(input: InputStream, offset: Long) {
        var remaining = offset.coerceAtLeast(0L)
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                if (input.read() < 0) {
                    throw FtpException("The local file is shorter than the resume position.")
                }
                remaining--
            }
        }
    }

    /**
     * The queue can have two jobs running and each folder can use two workers. A
     * shared gate keeps at most two actual file copies active on the device.
     */
    private fun acquireTransferSlot() {
        while (true) {
            if (cancelled) throw FtpException("The operation was canceled.")
            try {
                if (transferGate.tryAcquire(100, TimeUnit.MILLISECONDS)) return
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw FtpException("The operation was canceled.", 0, e)
            }
        }
    }

    // ---------------------------------------------------------------------------------
    // Control channel
    // ---------------------------------------------------------------------------------

    private fun command(commandText: String): Response {
        sendCommand(commandText)
        return readResponse()
    }

    private fun sendCommand(commandText: String) {
        if (commandText.any { it == '\r' || it == '\n' }) throw FtpException("The command contains invalid new-line characters.")
        val ctrl = control ?: throw FtpException("The connection to the server is not open.")
        try {
            ctrl.writer.write(commandText)
            ctrl.writer.write("\r\n")
            ctrl.writer.flush()
        } catch (e: Exception) {
            throw FtpException("Could not send the command to the server.", 0, e)
        }
    }

    private fun readResponse(ctrl: Control = control ?: throw FtpException("The connection to the server is not open.")): Response {
        val first = try {
            ctrl.reader.readLine()
        } catch (e: Exception) {
            throw FtpException("The connection to the server was lost.", 0, e)
        } ?: throw FtpException("The server closed the connection.")
        if (first.length < 3) throw FtpException("The server sent an unexpected reply: $first")
        val code = first.substring(0, 3).toIntOrNull() ?: throw FtpException("The server sent an unexpected reply: $first")
        var message = if (first.length > 4) first.substring(4) else ""
        if (first.length > 3 && first[3] == '-') {
            val builder = StringBuilder(message)
            while (true) {
                val line = try {
                    ctrl.reader.readLine()
                } catch (e: Exception) {
                    throw FtpException("The connection to the server was lost.", 0, e)
                } ?: throw FtpException("The server closed the connection.")
                val end = line.length >= 3 && line.substring(0, 3) == code.toString() &&
                    (line.length == 3 || line[3] == ' ')
                if (end) {
                    if (line.length > 4) builder.append('\n').append(line.substring(4))
                    break
                }
                builder.append('\n').append(line)
            }
            message = builder.toString()
        }
        return Response(code, message)
    }

    private fun describeResponse(response: Response): String =
        if (response.message.isBlank()) response.code.toString() else "${response.code} ${response.message}"

    private fun validateRemotePath(normalizedPath: String) {
        if (normalizedPath.any { it == '\r' || it == '\n' || it == '\u0000' }) {
            throw FtpException("The remote path contains invalid characters.")
        }
    }

    private fun buildSslContext(trustInvalid: Boolean): SSLContext {
        val context = SSLContext.getInstance("TLS")
        if (trustInvalid) {
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            context.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        } else {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as java.security.KeyStore?)
            context.init(null, factory.trustManagers, SecureRandom())
        }
        return context
    }

    private fun wrapClientTls(socket: Socket, host: String, port: Int, verifyHostname: Boolean): SSLSocket {
        val context = sslContext ?: throw FtpException("TLS was not initialized.")
        val ssl = context.socketFactory.createSocket(socket, host, port, true) as SSLSocket
        ssl.useClientMode = true
        ssl.soTimeout = READ_TIMEOUT_MS
        if (verifyHostname && !site.trustInvalidCertificate) {
            val parameters = ssl.sslParameters
            parameters.endpointIdentificationAlgorithm = "HTTPS"
            ssl.sslParameters = parameters
        }
        ssl.startHandshake()
        return ssl
    }

    private fun <T> guard(block: () -> T): T {
        try {
            return block()
        } catch (e: FtpException) {
            throw e
        } catch (e: Exception) {
            if (cancelled) throw FtpException("The operation was canceled.", 0, e)
            throw FtpException(describeException(e, site.trustInvalidCertificate), 0, e)
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val DATA_CONNECT_TIMEOUT_MS = 15_000
        const val DATA_READ_TIMEOUT_MS = 60_000
        private const val PASSIVE_RETRY_ROUNDS = 2
        /** Request large kernel buffers for FTP data sockets to keep high-latency TCP pipes full. */
        private const val DATA_SOCKET_BUFFER_SIZE = 1 * 1024 * 1024
        /** Copy buffer for transfers: larger chunks keep TLS and storage syscalls efficient. */
        const val BUFFER_SIZE = 262_144
        const val MAX_LISTING_BYTES = 32 * 1024 * 1024
        const val MAX_TREE_DEPTH = 64
        private const val MAX_CONCURRENT_FILE_TRANSFERS = 2
        private val transferGate = Semaphore(MAX_CONCURRENT_FILE_TRANSFERS, true)

        fun describeException(throwable: Throwable?, trustInvalidCertificate: Boolean = false): String {
            if (throwable == null) return "Unknown error."
            val message = throwable.message.orEmpty()
            return when (throwable) {
                is FtpException -> message
                is SocketTimeoutException -> "The server did not respond in time. Check the host, port, and passive-mode setting."
                is UnknownHostException -> "The server host name could not be found. Check the host name."
                is ConnectException -> "Could not connect to the server. Check the host, port, firewall, and passive-mode setting."
                is SSLPeerUnverifiedException ->
                    if (trustInvalidCertificate) "Could not establish a secure TLS connection. Check that the server supports explicit FTPS on this port."
                    else "TLS certificate validation failed. Enable \"Trust invalid TLS certificate\" only for servers you trust."
                is SSLException -> {
                    if (!trustInvalidCertificate && (message.contains("certificate", true) || message.contains("trust", true) ||
                            message.contains("hostname", true) || message.contains("verify", true))
                    ) {
                        "TLS certificate validation failed. Enable \"Trust invalid TLS certificate\" only for servers you trust."
                    } else {
                        "Could not establish a secure TLS connection. Check that the server supports explicit FTPS on this port."
                    }
                }
                else -> message.ifBlank { throwable.javaClass.simpleName }
            }
        }
    }
}
