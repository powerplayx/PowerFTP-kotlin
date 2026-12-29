package com.powerftp.kotlin.core

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.RandomAccessFile
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLSocket

class FtpServerStartException(message: String, cause: Throwable? = null) : Exception(message, cause)

enum class ServeTransferDirection { UPLOAD, DOWNLOAD }

/** A transfer currently being served by the built-in server. */
data class ServeTransfer(
    val id: Long,
    val direction: ServeTransferDirection,
    val name: String,
    val clientAddress: String,
    val bytesTransferred: Long = 0,
    val totalBytes: Long = -1,
    val startedAt: Long = System.currentTimeMillis()
) {
    val isUpload: Boolean get() = direction == ServeTransferDirection.UPLOAD

    /** Percent complete for downloads, or null when the size is not known. */
    val percent: Int?
        get() = if (totalBytes > 0) {
            ((bytesTransferred.coerceIn(0, totalBytes) * 100) / totalBytes).toInt()
        } else {
            null
        }
}

/**
 * Small dependency-free FTP / explicit-FTPS server for receiving files on a local network.
 * It supports passive mode, authentication, uploads, downloads, navigation and basic file
 * management. With a [TlsIdentity] it requires AUTH TLS and PROT P. The server never
 * leaves its configured root folder and does not follow symlinks inside it.
 */
class FtpServer(
    rootDirectory: File,
    username: String,
    password: String,
    val tls: TlsIdentity?,
    private val onFileReceived: (File) -> Unit = {},
    private val onClientsChanged: (Int) -> Unit = {},
    private val onTransfersChanged: (List<ServeTransfer>) -> Unit = {}
) : Closeable {
    private val lock = Any()
    private val dataLock = Any()
    private val transferLock = Any()
    private val sessions = LinkedHashSet<FtpSession>()
    private val activeTransfers = LinkedHashMap<Long, ServeTransfer>()
    private var nextTransferId = 1L
    @Volatile private var running = false
    private var listener: ServerSocket? = null
    private var acceptThread: Thread? = null

    val rootPath: String = rootDirectory.canonicalPath
    private val rootDirectory: File = File(rootPath)
    private val rootPrefix: String = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
    private val userName: String = username.trim()
    private val passWord: String = password

    val isRunning: Boolean get() = running
    val clientCount: Int get() = synchronized(lock) { sessions.size }

    fun start(port: Int) {
        if (!rootDirectory.isDirectory) throw IOException("The receive folder does not exist: $rootPath")
        if (userName.isEmpty()) throw IllegalArgumentException("A username is required.")
        if (userName.any { it.code < 32 }) throw IllegalArgumentException("The username cannot contain line breaks or control characters.")
        if (passWord.isEmpty()) throw IllegalArgumentException("A password is required.")
        if (passWord.any { it.code < 32 }) throw IllegalArgumentException("The password cannot contain line breaks or control characters.")
        if (port !in 1..65535) throw IllegalArgumentException("The port must be between 1 and 65535.")
        synchronized(lock) {
            if (running) throw IllegalStateException("The FTP server is already running.")
        }
        val serverSocket = ServerSocket()
        try {
            serverSocket.reuseAddress = true
            serverSocket.bind(InetSocketAddress(port), 16)
        } catch (e: Exception) {
            try { serverSocket.close() } catch (_: Exception) {}
            throw FtpServerStartException(
                "Could not listen on port $port. The port may already be in use. ${e.message.orEmpty()}".trim(),
                e
            )
        }
        synchronized(lock) {
            if (running) {
                try { serverSocket.close() } catch (_: Exception) {}
                throw IllegalStateException("The FTP server is already running.")
            }
            listener = serverSocket
            running = true
            acceptThread = Thread({ acceptLoop(serverSocket) }, "PowerFTP FTP accept").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        val serverSocket: ServerSocket?
        val snapshot: List<FtpSession>
        synchronized(lock) {
            if (!running) return
            running = false
            serverSocket = listener
            listener = null
            snapshot = sessions.toList()
            sessions.clear()
        }
        try { serverSocket?.close() } catch (_: Exception) {}
        for (session in snapshot) {
            try { session.close() } catch (_: Exception) {}
        }
        clearTransfers()
        raiseClientsChanged(0)
    }

    override fun close() = stop()

    private fun acceptLoop(serverSocket: ServerSocket) {
        while (running) {
            var client: Socket? = null
            try {
                client = serverSocket.accept()
            } catch (_: SocketException) {
                if (!running) break else continue
            } catch (_: Exception) {
                if (!running) break else continue
            }
            if (client == null) continue
            var session: FtpSession? = null
            var tooMany = false
            synchronized(lock) {
                if (!running) {
                    try { client.close() } catch (_: Exception) {}
                    return
                }
                if (sessions.size >= MAX_SESSIONS) {
                    tooMany = true
                } else {
                    try {
                        session = FtpSession(client)
                        sessions.add(session!!)
                    } catch (_: Exception) {
                        try { client.close() } catch (_: Exception) {}
                    }
                }
            }
            if (tooMany) {
                try {
                    client.getOutputStream().write("421 Too many connections.\r\n".toByteArray(StandardCharsets.UTF_8))
                    client.getOutputStream().flush()
                } catch (_: Exception) {
                }
                try { client.close() } catch (_: Exception) {}
                continue
            }
            val created = session
            if (created != null) {
                raiseClientsChanged(synchronized(lock) { sessions.size })
                Thread({ created.run() }, "PowerFTP FTP session").apply {
                    isDaemon = true
                    start()
                }
            }
        }
    }

    private fun sessionEnded(session: FtpSession) {
        val removed = synchronized(lock) { sessions.remove(session) }
        if (removed) raiseClientsChanged(synchronized(lock) { sessions.size })
    }

    private fun raiseFileReceived(file: File) {
        try { onFileReceived(file) } catch (_: Exception) {}
    }

    private fun startTransfer(
        direction: ServeTransferDirection,
        name: String,
        clientAddress: String,
        totalBytes: Long
    ): Long {
        val id: Long
        val snapshot: List<ServeTransfer>
        synchronized(transferLock) {
            id = nextTransferId++
            activeTransfers[id] = ServeTransfer(
                id = id,
                direction = direction,
                name = name,
                clientAddress = clientAddress,
                totalBytes = totalBytes
            )
            snapshot = activeTransfers.values.toList()
        }
        raiseTransfersChanged(snapshot)
        return id
    }

    private fun updateTransfer(id: Long, bytes: Long) {
        val snapshot = synchronized(transferLock) {
            val current = activeTransfers[id] ?: return@synchronized null
            activeTransfers[id] = current.copy(bytesTransferred = bytes.coerceAtLeast(0L))
            activeTransfers.values.toList()
        } ?: return
        raiseTransfersChanged(snapshot)
    }

    private fun finishTransfer(id: Long) {
        val snapshot = synchronized(transferLock) {
            if (activeTransfers.remove(id) == null) return@synchronized null
            activeTransfers.values.toList()
        } ?: return
        raiseTransfersChanged(snapshot)
    }

    private fun clearTransfers() {
        val hadTransfers = synchronized(transferLock) {
            val any = activeTransfers.isNotEmpty()
            activeTransfers.clear()
            any
        }
        if (hadTransfers) raiseTransfersChanged(emptyList())
    }

    private fun raiseTransfersChanged(transfers: List<ServeTransfer>) {
        try { onTransfersChanged(transfers) } catch (_: Exception) {}
    }

    private fun raiseClientsChanged(count: Int) {
        try { onClientsChanged(count) } catch (_: Exception) {}
    }

    private inner class FtpSession(private val rawSocket: Socket) {
        private var controlSocket: Socket = rawSocket
        private var reader: BufferedReader? = null
        private var writer: BufferedWriter? = null
        private var passiveListener: ServerSocket? = null
        private var activeListener: ServerSocket? = null
        private var activeDataSocket: Socket? = null
        private var authenticated = false
        private var pendingUser = ""
        private var currentDirectory = "/"
        private var renameFromVirtual: String? = null
        private var restOffset: Long = 0L
        private var failedLogins = 0
        private var tlsActive = false
        private var protPrivate = false
        @Volatile private var closed = false

        fun run() {
            try {
                rawSocket.tcpNoDelay = true
                rawSocket.soTimeout = 600_000
                reader = BufferedReader(InputStreamReader(controlSocket.getInputStream(), StandardCharsets.UTF_8), 4096)
                writer = BufferedWriter(OutputStreamWriter(controlSocket.getOutputStream(), StandardCharsets.UTF_8), 4096)
                send("220 PowerFTP Serve ready. Login required.")
                while (!closed) {
                    val line = try {
                        reader?.readLine()
                    } catch (_: SocketTimeoutException) {
                        null
                    } catch (_: Exception) {
                        null
                    }
                    if (line == null) break
                    if (!processLine(line)) break
                }
            } catch (_: Exception) {
            } finally {
                close()
                sessionEnded(this)
            }
        }

        fun close() {
            if (closed) return
            closed = true
            closeDataChannels()
            // Close the sockets before touching the buffered readers and writers. The
            // session thread can be blocked in readLine() while holding BufferedReader's
            // lock, so closing the reader first from the service's main thread waits for
            // the 10-minute socket timeout and makes Android show an ANR. Closing the
            // socket unblocks the read immediately.
            try { controlSocket.close() } catch (_: Exception) {}
            try { rawSocket.close() } catch (_: Exception) {}
        }

        private fun processLine(line: String): Boolean {
            if (line.length > MAX_COMMAND_LENGTH) {
                send("500 Command line too long.")
                return true
            }
            if (line.isEmpty()) {
                send("500 Empty command.")
                return true
            }
            val space = line.indexOf(' ')
            val command: String
            val rawArg: String
            if (space < 0) {
                command = line.uppercase(Locale.US)
                rawArg = ""
            } else {
                command = line.substring(0, space).uppercase(Locale.US)
                rawArg = line.substring(space + 1)
            }
            val arg = rawArg.trim()
            return try {
                dispatch(command, rawArg, arg)
            } catch (e: Exception) {
                try { send("451 Requested action aborted: ${sanitize(e.message)}") } catch (_: Exception) {}
                true
            }
        }

        private fun dispatch(command: String, rawArg: String, arg: String): Boolean {
            if ((command == "USER" || command == "PASS") && tls != null && !tlsActive) {
                send("534 Policy requires TLS. Send AUTH TLS first.")
                return true
            }
            when (command) {
                "USER" -> {
                    authenticated = false
                    pendingUser = arg
                    send("331 Password required.")
                    return true
                }
                "PASS" -> {
                    if (pendingUser.isEmpty()) {
                        send("503 Login with USER first.")
                        return true
                    }
                    val userOk = MessageDigest.isEqual(
                        pendingUser.toByteArray(StandardCharsets.UTF_8),
                        userName.toByteArray(StandardCharsets.UTF_8)
                    )
                    val passOk = MessageDigest.isEqual(
                        rawArg.toByteArray(StandardCharsets.UTF_8),
                        passWord.toByteArray(StandardCharsets.UTF_8)
                    )
                    if (userOk && passOk) {
                        authenticated = true
                        pendingUser = ""
                        failedLogins = 0
                        send("230 Login successful.")
                    } else {
                        authenticated = false
                        failedLogins++
                        if (failedLogins >= MAX_FAILED_LOGINS) {
                            send("421 Too many failed login attempts.")
                            return false
                        }
                        try { Thread.sleep(300) } catch (_: InterruptedException) {}
                        send("530 Login incorrect.")
                    }
                    return true
                }
                "QUIT" -> {
                    send("221 Goodbye.")
                    return false
                }
                "NOOP" -> {
                    send("200 OK.")
                    return true
                }
                "SYST" -> {
                    send("215 UNIX Type: L8")
                    return true
                }
                "FEAT" -> {
                    sendMultiline(
                        "211-Features:",
                        buildList {
                            if (tls != null) {
                                add(" AUTH TLS")
                                add(" PBSZ")
                                add(" PROT")
                            }
                            add(" UTF8")
                            add(" SIZE")
                            add(" MDTM")
                            add(" MLSD")
                            add(" PASV")
                            add(" EPSV")
                            add(" REST STREAM")
                        },
                        "211 End"
                    )
                    return true
                }
                "OPTS" -> {
                    if (arg.startsWith("UTF8", ignoreCase = true)) send("200 UTF8 enabled.")
                    else send("501 Option not supported.")
                    return true
                }
                "AUTH" -> {
                    if (tls == null) {
                        send("502 TLS is not supported by PowerFTP Serve.")
                        return true
                    }
                    if (tlsActive) {
                        send("503 TLS is already active.")
                        return true
                    }
                    val authType = arg.uppercase(Locale.US)
                    if (authType != "TLS" && authType != "SSL") {
                        send("504 Unsupported AUTH type. Use AUTH TLS.")
                        return true
                    }
                    send("234 AUTH TLS successful. Proceeding with TLS handshake.")
                    return upgradeControlToTls()
                }
                "PBSZ" -> {
                    if (!tlsActive) send("503 PBSZ requires AUTH TLS.") else send("200 PBSZ=0")
                    return true
                }
                "PROT" -> {
                    if (!tlsActive) {
                        send("503 PROT requires AUTH TLS.")
                        return true
                    }
                    when (arg.uppercase(Locale.US)) {
                        "P" -> {
                            protPrivate = true
                            send("200 Protection level set to Private.")
                        }
                        "C" -> {
                            protPrivate = false
                            send("200 Protection level set to Clear.")
                        }
                        else -> send("504 Protection level not supported.")
                    }
                    return true
                }
                "CLNT" -> {
                    send("200 Client name noted.")
                    return true
                }
                "HELP" -> {
                    send("214 Commands: AUTH PBSZ PROT USER PASS QUIT NOOP SYST FEAT OPTS PWD CWD CDUP TYPE MODE STRU PASV EPSV LIST NLST MLSD RETR STOR REST SIZE MDTM DELE MKD RMD RNFR RNTO ABOR.")
                    return true
                }
                "STAT" -> {
                    send("211 PowerFTP Serve")
                    return true
                }
                "TYPE" -> {
                    val type = arg.uppercase(Locale.US)
                    if (type == "I" || type == "A" || type == "L 8" || type == "L8") {
                        send("200 Type set to ${if (type.isNotEmpty()) type.substring(0, 1) else "I"}.")
                    } else {
                        send("504 Type not supported.")
                    }
                    return true
                }
                "MODE" -> {
                    if (arg.equals("S", ignoreCase = true)) send("200 Mode set to S.") else send("504 Mode not supported.")
                    return true
                }
                "STRU" -> {
                    if (arg.equals("F", ignoreCase = true)) send("200 Structure set to F.") else send("504 Structure not supported.")
                    return true
                }
                "ALLO" -> {
                    send("202 Allocation not necessary.")
                    return true
                }
            }

            if (!authenticated) {
                send("530 Not logged in.")
                return true
            }

            return when (command) {
                "PWD", "XPWD" -> {
                    send("257 ${quotePath(currentDirectory)} is the current directory.")
                    true
                }
                "CWD", "XCWD" -> {
                    val virtualPath = normalizeVirtualPath(arg, currentDirectory)
                    val local = resolveVirtual(virtualPath)
                    if (local != null && local.isDirectory) {
                        currentDirectory = virtualPath
                        send("250 Directory changed.")
                    } else {
                        send("550 Failed to change directory.")
                    }
                    true
                }
                "CDUP", "XCUP" -> {
                    val parent = normalizeVirtualPath("..", currentDirectory)
                    val local = resolveVirtual(parent)
                    if (local != null && local.isDirectory) {
                        currentDirectory = parent
                        send("250 Directory changed.")
                    } else {
                        send("550 Failed to change directory.")
                    }
                    true
                }
                "PASV" -> {
                    val local = controlLocalAddress()
                    if (local == null || local.address.size != 4) {
                        send("522 Network protocol not supported, use EPSV.")
                        return true
                    }
                    val passivePort = openPassiveListener()
                    if (passivePort <= 0) {
                        send("425 Could not open passive data port.")
                        return true
                    }
                    val address = local.address
                    send(
                        "227 Entering Passive Mode (${address[0].toInt() and 0xff},${address[1].toInt() and 0xff}," +
                            "${address[2].toInt() and 0xff},${address[3].toInt() and 0xff},${passivePort / 256},${passivePort % 256})."
                    )
                    true
                }
                "EPSV" -> {
                    val passivePort = openPassiveListener()
                    if (passivePort <= 0) send("425 Could not open passive data port.")
                    else send("229 Entering Extended Passive Mode (|||$passivePort|).")
                    true
                }
                "PORT", "EPRT" -> {
                    closePassiveListener()
                    send("502 Active mode is not supported. Enable passive mode on the client.")
                    true
                }
                "LIST", "NLST" -> {
                    if (!requirePrivateData()) return true
                    handleListing(command == "NLST", arg)
                }
                "MLSD" -> {
                    if (!requirePrivateData()) return true
                    handleMlsd(arg)
                }
                "REST" -> {
                    val offset = arg.toLongOrNull()
                    if (offset == null || offset < 0) {
                        send("501 Invalid restart position.")
                    } else {
                        restOffset = offset
                        send("350 Restart position accepted ($offset).")
                    }
                    true
                }
                "STOR" -> {
                    if (!requirePrivateData()) return true
                    handleStor(arg)
                }
                "RETR" -> {
                    if (!requirePrivateData()) return true
                    handleRetr(arg)
                }
                "SIZE" -> {
                    val virtualPath = normalizeVirtualPath(arg, currentDirectory)
                    val local = resolveVirtual(virtualPath)
                    if (local != null && local.isFile) {
                        send("213 ${local.length()}")
                    } else {
                        send("550 Could not get file size.")
                    }
                    true
                }
                "MDTM" -> {
                    val virtualPath = normalizeVirtualPath(arg, currentDirectory)
                    val local = resolveVirtual(virtualPath)
                    if (local != null && local.isFile) {
                        try {
                            val formatter = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                                timeZone = java.util.TimeZone.getTimeZone("UTC")
                            }
                            send("213 ${formatter.format(Date(local.lastModified()))}")
                        } catch (_: Exception) {
                            send("550 Could not get modification time.")
                        }
                    } else {
                        send("550 Could not get modification time.")
                    }
                    true
                }
                "DELE" -> {
                    val virtualPath = normalizeVirtualPath(arg, currentDirectory)
                    val local = resolveVirtual(virtualPath)
                    if (local == null || isRootPath(virtualPath) || !local.isFile) {
                        send("550 Could not delete file.")
                    } else if (local.delete()) {
                        send("250 File deleted.")
                    } else {
                        send("550 Could not delete file.")
                    }
                    true
                }
                "MKD", "XMKD" -> {
                    val virtualPath = normalizeVirtualPath(arg, currentDirectory)
                    val local = resolveVirtual(virtualPath)
                    if (local == null || isRootPath(virtualPath) || local.exists()) {
                        send("550 Could not create directory.")
                    } else {
                        val parent = local.parentFile
                        if (parent == null || !parent.isDirectory) {
                            send("550 Parent directory does not exist.")
                        } else if (local.mkdir()) {
                            send("257 ${quotePath(virtualPath)} created.")
                        } else {
                            send("550 Could not create directory.")
                        }
                    }
                    true
                }
                "RMD", "XRMD" -> {
                    val virtualPath = normalizeVirtualPath(arg, currentDirectory)
                    val local = resolveVirtual(virtualPath)
                    if (local == null || isRootPath(virtualPath) || !local.isDirectory) {
                        send("550 Could not remove directory.")
                    } else if (local.delete()) {
                        send("250 Directory removed.")
                    } else {
                        send("550 Could not remove directory.")
                    }
                    true
                }
                "RNFR" -> {
                    val virtualPath = normalizeVirtualPath(arg, currentDirectory)
                    val local = resolveVirtual(virtualPath)
                    if (local == null || isRootPath(virtualPath) || (!local.isFile && !local.isDirectory)) {
                        renameFromVirtual = null
                        send("550 File or directory not found.")
                    } else {
                        renameFromVirtual = virtualPath
                        send("350 Ready for RNTO.")
                    }
                    true
                }
                "RNTO" -> {
                    val sourceVirtual = renameFromVirtual
                    if (sourceVirtual == null) {
                        send("503 RNFR required first.")
                        return true
                    }
                    renameFromVirtual = null
                    val sourceLocal = resolveVirtual(sourceVirtual)
                    val targetVirtual = normalizeVirtualPath(arg, currentDirectory)
                    val targetLocal = resolveVirtual(targetVirtual)
                    if (sourceLocal == null || targetLocal == null || isRootPath(targetVirtual) ||
                        targetLocal.exists() || (!sourceLocal.isFile && !sourceLocal.isDirectory)
                    ) {
                        send("550 Rename failed.")
                    } else if (sourceLocal.renameTo(targetLocal)) {
                        send("250 Rename successful.")
                        if (uploadPartOriginalName(sourceLocal.name) != null &&
                            uploadPartOriginalName(targetLocal.name) == null
                        ) {
                            raiseFileReceived(targetLocal)
                        }
                    } else {
                        send("550 Rename failed.")
                    }
                    true
                }
                "ABOR" -> {
                    restOffset = 0
                    closePassiveListener()
                    send("226 Abort successful.")
                    true
                }
                "APPE", "STOU" -> {
                    send("502 Command not supported by PowerFTP Serve.")
                    true
                }
                else -> {
                    send("502 Command not implemented.")
                    true
                }
            }
        }

        private fun handleListing(namesOnly: Boolean, arg: String): Boolean {
            val includeHidden = listIncludesHidden(arg)
            val targetArg = stripListOptions(arg)
            val virtualPath = normalizeVirtualPath(targetArg, currentDirectory)
            val local = resolveVirtual(virtualPath)
            if (local == null) {
                send("550 Failed to list directory.")
                return true
            }
            val listing = buildListing(local, namesOnly, includeHidden)
            if (listing == null) {
                send("550 Failed to list directory.")
                return true
            }
            val listener = takePassiveListener()
            if (listener == null) {
                send("425 Use PASV or EPSV first.")
                return true
            }
            send("150 Here comes the directory listing.")
            val data = acceptData(listener)
            if (data == null) {
                send("425 Could not open data connection.")
                return true
            }
            try {
                val socket = openDataStream(data)
                val output = socket.getOutputStream()
                output.write(listing.toByteArray(StandardCharsets.UTF_8))
                output.flush()
                try { socket.close() } catch (_: Exception) {}
                send("226 Directory send OK.")
            } catch (_: Exception) {
                send("426 Connection closed; transfer aborted.")
            } finally {
                releaseDataClient(data)
            }
            return true
        }

        private fun handleMlsd(arg: String): Boolean {
            val virtualPath = normalizeVirtualPath(arg, currentDirectory)
            val local = resolveVirtual(virtualPath)
            if (local == null) {
                send("550 Failed to list directory.")
                return true
            }
            val listing = buildMlsdListing(local)
            if (listing == null) {
                send("550 Failed to list directory.")
                return true
            }
            val listener = takePassiveListener()
            if (listener == null) {
                send("425 Use PASV or EPSV first.")
                return true
            }
            send("150 Here comes the directory listing.")
            val data = acceptData(listener)
            if (data == null) {
                send("425 Could not open data connection.")
                return true
            }
            try {
                val socket = openDataStream(data)
                val output = socket.getOutputStream()
                output.write(listing.toByteArray(StandardCharsets.UTF_8))
                output.flush()
                try { socket.close() } catch (_: Exception) {}
                send("226 Directory send OK.")
            } catch (_: Exception) {
                send("426 Connection closed; transfer aborted.")
            } finally {
                releaseDataClient(data)
            }
            return true
        }

        private fun handleStor(arg: String): Boolean {
            val offset = restOffset
            restOffset = 0L
            val virtualPath = normalizeVirtualPath(arg, currentDirectory)
            val local = resolveVirtual(virtualPath)
            if (local == null || local.isDirectory) {
                send("550 Could not create file.")
                return true
            }
            if (offset > 0) {
                if (!local.isFile) {
                    send("550 The file to resume does not exist.")
                    return true
                }
                if (offset > local.length()) {
                    send("554 The restart position is beyond the end of the file.")
                    return true
                }
            }
            val parent = local.parentFile
            if (parent == null || !parent.isDirectory) {
                send("553 Parent directory does not exist.")
                return true
            }
            val listener = takePassiveListener()
            if (listener == null) {
                send("425 Use PASV or EPSV first.")
                return true
            }
            send("150 Ok to send data.")
            val data = acceptData(listener)
            if (data == null) {
                send("425 Could not open data connection.")
                return true
            }
            val transferId = startTransfer(
                ServeTransferDirection.UPLOAD,
                uploadPartOriginalName(local.name) ?: local.name,
                clientAddress(),
                -1L
            )
            try {
                var target: RandomAccessFile? = null
                var completed = false
                try {
                    val socket = openDataStream(data)
                    val input = socket.getInputStream()
                    target = RandomAccessFile(local, "rw")
                    if (offset == 0L) target.setLength(0L) else target.setLength(offset)
                    target.seek(offset)
                    val buffer = ByteArray(BUFFER_SIZE)
                    var received = offset
                    var lastProgressAt = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        target.write(buffer, 0, read)
                        received += read
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= 100L) {
                            updateTransfer(transferId, received)
                            lastProgressAt = now
                        }
                    }
                    try { socket.close() } catch (_: Exception) {}
                    updateTransfer(transferId, received)
                    completed = true
                } catch (_: Exception) {
                    try {
                        if (!closed) send("426 Upload interrupted; partial data kept for resume.")
                    } catch (_: Exception) {}
                } finally {
                    try { target?.close() } catch (_: Exception) {}
                    releaseDataClient(data)
                }
                if (!completed || closed) return true
                send("226 Transfer complete.")
                // A resumable client uploads into a hidden part and announces the final
                // destination when it renames that part into place.
                if (uploadPartOriginalName(local.name) == null) raiseFileReceived(local)
                return true
            } finally {
                finishTransfer(transferId)
            }
        }

        private fun handleRetr(arg: String): Boolean {
            val offset = restOffset
            restOffset = 0L
            val virtualPath = normalizeVirtualPath(arg, currentDirectory)
            val local = resolveVirtual(virtualPath)
            if (local == null || !local.isFile) {
                send("550 Could not open file.")
                return true
            }
            if (offset < 0 || offset > local.length()) {
                send("554 The restart position is beyond the end of the file.")
                return true
            }
            val listener = takePassiveListener()
            if (listener == null) {
                send("425 Use PASV or EPSV first.")
                return true
            }
            val source = try {
                RandomAccessFile(local, "r").also { if (offset > 0) it.seek(offset) }
            } catch (_: Exception) {
                try { listener.close() } catch (_: Exception) {}
                send("550 Could not open file.")
                return true
            }
            send("150 Opening data connection.")
            val data = acceptData(listener)
            if (data == null) {
                try { source.close() } catch (_: Exception) {}
                send("425 Could not open data connection.")
                return true
            }
            val transferId = startTransfer(
                ServeTransferDirection.DOWNLOAD,
                local.name,
                clientAddress(),
                local.length()
            )
            try {
                try {
                    val socket = openDataStream(data)
                    val output = socket.getOutputStream()
                    val buffer = ByteArray(BUFFER_SIZE)
                    var sent = offset
                    var lastProgressAt = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        sent += read
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= 100L) {
                            updateTransfer(transferId, sent)
                            lastProgressAt = now
                        }
                    }
                    output.flush()
                    try { socket.close() } catch (_: Exception) {}
                    updateTransfer(transferId, sent)
                    send("226 Transfer complete.")
                } catch (_: Exception) {
                    send("426 Connection closed; transfer aborted.")
                } finally {
                    try { source.close() } catch (_: Exception) {}
                    releaseDataClient(data)
                }
                return true
            } finally {
                finishTransfer(transferId)
            }
        }

        private fun buildListing(localPath: File, namesOnly: Boolean, includeHidden: Boolean): String? {
            return try {
                val builder = StringBuilder()
                if (localPath.isDirectory) {
                    val children = localPath.listFiles() ?: return null
                    children.sortedBy { it.name.lowercase(Locale.US) }.forEach { child ->
                        val name = child.name
                        if (!isSafeSegment(name) || isSymbolicLink(child)) return@forEach
                        if (!includeHidden && name.startsWith(".")) return@forEach
                        if (namesOnly) {
                            builder.append(name).append("\r\n")
                        } else {
                            builder.append(formatListingEntry(name, child, child.isDirectory)).append("\r\n")
                        }
                    }
                } else if (localPath.isFile) {
                    val name = localPath.name
                    if (!isSafeSegment(name)) return null
                    if (namesOnly) builder.append(name).append("\r\n")
                    else builder.append(formatListingEntry(name, localPath, false)).append("\r\n")
                } else {
                    return null
                }
                builder.toString()
            } catch (_: Exception) {
                null
            }
        }

        private fun buildMlsdListing(localPath: File): String? {
            return try {
                val builder = StringBuilder()
                if (localPath.isDirectory) {
                    val children = localPath.listFiles() ?: return null
                    children.sortedBy { it.name.lowercase(Locale.US) }.forEach { child ->
                        val name = child.name
                        if (!isSafeSegment(name) || isSymbolicLink(child)) return@forEach
                        builder.append(formatMlsdEntry(name, child, child.isDirectory)).append("\r\n")
                    }
                } else if (localPath.isFile) {
                    val name = localPath.name
                    if (!isSafeSegment(name)) return null
                    builder.append(formatMlsdEntry(name, localPath, false)).append("\r\n")
                } else {
                    return null
                }
                builder.toString()
            } catch (_: Exception) {
                null
            }
        }

        private fun formatMlsdEntry(name: String, fullPath: File, isDirectory: Boolean): String {
            var size = 0L
            var modified = System.currentTimeMillis()
            try {
                if (!isDirectory) size = fullPath.length()
                val time = fullPath.lastModified()
                if (time > 0) modified = time
            } catch (_: Exception) {
            }
            val dateText = try {
                SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.format(Date(modified))
            } catch (_: Exception) {
                SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.format(Date())
            }
            val type = if (isDirectory) "dir" else "file"
            val mode = if (isDirectory) "0755" else "0644"
            return "type=$type;size=$size;modify=$dateText;UNIX.mode=$mode;UNIX.owner=owner; $name"
        }

        private fun formatListingEntry(name: String, fullPath: File, isDirectory: Boolean): String {
            var size = 0L
            var modified = System.currentTimeMillis()
            try {
                if (isDirectory) {
                    val time = fullPath.lastModified()
                    if (time > 0) modified = time
                } else {
                    size = fullPath.length()
                    val time = fullPath.lastModified()
                    if (time > 0) modified = time
                }
            } catch (_: Exception) {
            }
            val dateText = try {
                val ageSeconds = (System.currentTimeMillis() - modified) / 1000.0
                if (ageSeconds > -15_552_000 && ageSeconds < 15_552_000) {
                    SimpleDateFormat("MMM dd HH:mm", Locale.US).format(Date(modified))
                } else {
                    SimpleDateFormat("MMM dd  yyyy", Locale.US).format(Date(modified))
                }
            } catch (_: Exception) {
                SimpleDateFormat("MMM dd HH:mm", Locale.US).format(Date())
            }
            val permissions = if (isDirectory) "drwxr-xr-x" else "-rw-r--r--"
            return "$permissions 1 owner group $size $dateText $name"
        }

        private fun requirePrivateData(): Boolean {
            if (tls != null && !protPrivate) {
                send("536 Data protection required. Send PROT P first.")
                return false
            }
            return true
        }

        private fun openDataStream(data: Socket): Socket {
            val identity = tls ?: return data
            val ssl = identity.sslContext.socketFactory.createSocket(
                data,
                data.inetAddress.hostAddress,
                data.port,
                true
            ) as SSLSocket
            ssl.useClientMode = false
            ssl.needClientAuth = false
            ssl.soTimeout = DATA_SOCKET_TIMEOUT_MS
            ssl.startHandshake()
            return ssl
        }

        private fun upgradeControlToTls(): Boolean {
            val identity = tls ?: return false
            return try {
                controlSocket.soTimeout = 30_000
                val ssl = identity.sslContext.socketFactory.createSocket(
                    controlSocket,
                    controlSocket.inetAddress.hostAddress,
                    controlSocket.port,
                    true
                ) as SSLSocket
                ssl.useClientMode = false
                ssl.needClientAuth = false
                ssl.soTimeout = 30_000
                ssl.startHandshake()
                controlSocket = ssl
                reader = BufferedReader(InputStreamReader(ssl.getInputStream(), StandardCharsets.UTF_8), 4096)
                writer = BufferedWriter(OutputStreamWriter(ssl.getOutputStream(), StandardCharsets.UTF_8), 4096)
                tlsActive = true
                ssl.soTimeout = 600_000
                true
            } catch (_: Exception) {
                tlsActive = false
                close()
                false
            }
        }

        // --- passive data plumbing -------------------------------------------------

        private fun openPassiveListener(): Int {
            closePassiveListener()
            val local = controlLocalAddress() ?: return 0
            try {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(InetSocketAddress(local, 0), 1)
                synchronized(dataLock) {
                    if (closed) {
                        try { server.close() } catch (_: Exception) {}
                        return 0
                    }
                    passiveListener = server
                }
                return server.localPort
            } catch (_: Exception) {
                return 0
            }
        }

        private fun takePassiveListener(): ServerSocket? {
            synchronized(dataLock) {
                if (closed) return null
                val listener = passiveListener
                passiveListener = null
                if (listener != null) activeListener = listener
                return listener
            }
        }

        private fun closePassiveListener() {
            val listener = synchronized(dataLock) {
                val current = passiveListener
                passiveListener = null
                current
            }
            try { listener?.close() } catch (_: Exception) {}
        }

        private fun closeDataChannels() {
            val waiting: ServerSocket?
            val accepting: ServerSocket?
            val data: Socket?
            synchronized(dataLock) {
                waiting = passiveListener
                passiveListener = null
                accepting = activeListener
                activeListener = null
                data = activeDataSocket
                activeDataSocket = null
            }
            try { waiting?.close() } catch (_: Exception) {}
            try { accepting?.close() } catch (_: Exception) {}
            try { data?.close() } catch (_: Exception) {}
        }

        private fun releaseDataClient(data: Socket) {
            synchronized(dataLock) {
                if (activeDataSocket === data) activeDataSocket = null
            }
            try { data.close() } catch (_: Exception) {}
        }

        private fun acceptData(listener: ServerSocket): Socket? {
            try {
                val deadline = System.currentTimeMillis() + 30_000
                val expected = controlRemoteAddress()
                while (true) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) return null
                    listener.soTimeout = remaining.toInt().coerceAtLeast(1)
                    val candidate = try {
                        listener.accept()
                    } catch (_: SocketTimeoutException) {
                        return null
                    } catch (_: Exception) {
                        return null
                    }
                    val remote = normalizeAddress(candidate.inetAddress)
                    if (expected == null || remote == null || expected == remote) {
                        var wasClosed = false
                        synchronized(dataLock) {
                            wasClosed = closed
                            if (!wasClosed) {
                                activeDataSocket = candidate
                                activeListener = null
                            }
                        }
                        if (wasClosed) {
                            try { candidate.close() } catch (_: Exception) {}
                            return null
                        }
                        try {
                            candidate.tcpNoDelay = true
                            candidate.soTimeout = DATA_SOCKET_TIMEOUT_MS
                        } catch (_: Exception) {
                        }
                        return candidate
                    }
                    try { candidate.close() } catch (_: Exception) {}
                }
            } finally {
                try { listener.close() } catch (_: Exception) {}
                synchronized(dataLock) {
                    if (activeListener === listener) activeListener = null
                }
            }
        }

        private fun controlLocalAddress(): InetAddress? {
            return try {
                normalizeAddress(controlSocket.localAddress)
            } catch (_: Exception) {
                null
            }
        }

        private fun controlRemoteAddress(): InetAddress? {
            return try {
                normalizeAddress(controlSocket.inetAddress)
            } catch (_: Exception) {
                null
            }
        }

        private fun clientAddress(): String =
            try { controlRemoteAddress()?.hostAddress.orEmpty() } catch (_: Exception) { "" }

        // --- virtual path helpers ---------------------------------------------------

        private fun resolveVirtual(virtualPath: String): File? {
            if (virtualPath.isEmpty() || virtualPath == "/") return rootDirectory
            val trimmed = virtualPath.trim('/')
            if (trimmed.isEmpty()) return rootDirectory
            var current = rootDirectory
            for (part in trimmed.split('/')) {
                if (!isSafeSegment(part)) return null
                val child = File(current, part)
                val canonical = try {
                    child.canonicalFile
                } catch (_: Exception) {
                    return null
                }
                if (!isInsideRoot(canonical)) return null
                if (isSymbolicLink(child)) return null
                current = child
            }
            return current
        }

        private fun isInsideRoot(candidate: File): Boolean =
            candidate.path == rootPath || candidate.path.startsWith(rootPrefix)

        private fun isRootPath(virtualPath: String): Boolean =
            virtualPath.isEmpty() || virtualPath == "/"

        private fun send(line: String) {
            if (closed) return
            val current = writer ?: return
            try {
                current.write(line)
                current.write("\r\n")
                current.flush()
            } catch (_: Exception) {
            }
        }

        private fun sendMultiline(first: String, lines: List<String>, last: String) {
            if (closed) return
            val current = writer ?: return
            try {
                current.write(first)
                current.write("\r\n")
                for (line in lines) {
                    current.write(line)
                    current.write("\r\n")
                }
                current.write(last)
                current.write("\r\n")
                current.flush()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        const val MAX_SESSIONS = 16
        private const val MAX_FAILED_LOGINS = 5
        private const val MAX_COMMAND_LENGTH = 8192
        /** Copy buffer for transfers: larger chunks keep TLS and storage syscalls efficient. */
        private const val BUFFER_SIZE = 262_144
        private const val DATA_SOCKET_TIMEOUT_MS = 60_000

        private fun sanitize(message: String?): String =
            if (message.isNullOrEmpty()) "Unknown error." else message.replace('\r', ' ').replace('\n', ' ')

        private fun quotePath(path: String?): String = "\"${(path ?: "/").replace("\"", "\"\"")}\""

        private fun stripListOptions(arg: String): String {
            if (arg.isEmpty()) return ""
            val tokens = arg.split(Regex("\\s+")).filter { it.isNotEmpty() }
            var pathStarted = false
            val parts = ArrayList<String>()
            for (token in tokens) {
                if (!pathStarted && token.startsWith("-")) continue
                pathStarted = true
                parts.add(token)
            }
            return parts.joinToString(" ")
        }

        private fun listIncludesHidden(arg: String): Boolean {
            var pathStarted = false
            for (token in arg.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                if (!pathStarted && token.startsWith("-")) {
                    if (token.lowercase(Locale.US).contains('a')) return true
                } else {
                    pathStarted = true
                }
            }
            return false
        }

        private fun normalizeVirtualPath(arg: String, baseDirectory: String): String {
            val raw = arg.replace('\\', '/')
            val base = baseDirectory.ifEmpty { "/" }
            val combined = when {
                raw.isEmpty() -> base
                raw.startsWith("/") -> raw
                base == "/" -> "/$raw"
                else -> "$base/$raw"
            }
            val stack = ArrayList<String>()
            for (part in combined.split('/')) {
                if (part.isEmpty() || part == ".") continue
                if (part == "..") {
                    if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                    continue
                }
                stack.add(part)
            }
            return if (stack.isEmpty()) "/" else "/" + stack.joinToString("/")
        }

        private fun isSafeSegment(segment: String): Boolean {
            if (segment.isEmpty() || segment == "." || segment == "..") return false
            if (segment.endsWith(" ") || segment.endsWith(".")) return false
            if (segment.any { it == '/' || it == '\\' || it.code < 32 }) return false
            var device = segment
            val dot = device.indexOf('.')
            if (dot >= 0) device = device.substring(0, dot)
            device = device.trimEnd(' ').uppercase(Locale.US)
            if (device == "CON" || device == "PRN" || device == "AUX" || device == "NUL") return false
            if (device.length == 4 && (device.startsWith("COM") || device.startsWith("LPT"))) {
                val digit = device[3]
                if (digit in '1'..'9') return false
            }
            return true
        }

        private fun isSymbolicLink(file: File): Boolean {
            return try {
                val parent = file.parentFile?.canonicalFile ?: return true
                val expected = File(parent, file.name).path
                file.canonicalPath != expected
            } catch (_: Exception) {
                true
            }
        }

        private fun normalizeAddress(address: InetAddress?): InetAddress? {
            if (address is Inet6Address) {
                val bytes = address.address
                if (bytes.size == 16) {
                    var mapped = true
                    for (i in 0 until 10) if (bytes[i].toInt() != 0) { mapped = false; break }
                    if (mapped && bytes[10].toInt() == 0 && bytes[11].toInt() == -1) {
                        return InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                    }
                }
            }
            return address
        }
    }
}
