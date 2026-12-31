package com.powerftp.kotlin.core

import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PassiveFallbackIntegrationTest {
    private fun newDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun testSite(port: Int): SiteProfile = SiteProfile(
        id = "passive-test",
        name = "Passive fallback test",
        host = "127.0.0.1",
        port = port,
        protocol = "ftp",
        username = "test",
        password = "secret",
        passiveMode = true
    )

    private class ServerTree(
        val files: Map<String, ByteArray>,
        val directories: Map<String, List<String>>
    )

    private fun fixtureTree(): ServerTree {
        val files = mapOf(
            "/pos/index.php" to "<?php echo 'pos'; ?>\n".toByteArray(),
            "/pos/assets/app.js" to "console.log('app');\n".toByteArray(),
            "/pos/assets/style.css" to "body { margin: 0; }\n".toByteArray(),
            "/pos/sub/data.bin" to ByteArray(4096) { (it % 251).toByte() }
        )
        val directories = mapOf(
            "/" to listOf("pos"),
            "/pos" to listOf("index.php", "assets", "sub"),
            "/pos/assets" to listOf("app.js", "style.css"),
            "/pos/sub" to listOf("data.bin")
        )
        return ServerTree(files, directories)
    }

    /**
     * Minimal FTP server that can make passive data handshakes fail. A failing
     * attempt advertises a closed loopback port so the client's connect is
     * refused immediately; a working attempt opens a listener for the next
     * LIST/RETR.
     */
    private class FaultyPassiveFtpServer(
        private val tree: ServerTree,
        private val failPassive: (attempt: Int) -> Boolean = { false },
        private val rejectPasv: Boolean = false
    ) : Closeable {
        private val controlServer = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        private val passiveAttempts = AtomicInteger(0)
        val commands = CopyOnWriteArrayList<String>()
        val port: Int get() = controlServer.localPort
        @Volatile private var closed = false
        @Volatile private var control: Socket? = null
        @Volatile private var passiveListener: ServerSocket? = null
        private val worker = Thread { run() }.apply { isDaemon = true }

        fun start(): FaultyPassiveFtpServer {
            worker.start()
            return this
        }

        override fun close() {
            closed = true
            runCatching { controlServer.close() }
            runCatching { control?.close() }
            runCatching { passiveListener?.close() }
            worker.join(2_000)
        }

        private fun run() {
            try {
                val accepted = controlServer.accept()
                control = accepted
                accepted.use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val writer = socket.getOutputStream().bufferedWriter()
                    reply(writer, "220 Passive fallback test server ready.")
                    var restOffset = 0L
                    while (!closed) {
                        val line = reader.readLine() ?: break
                        commands.add(line)
                        val space = line.indexOf(' ')
                        val cmd = (if (space >= 0) line.substring(0, space) else line).uppercase()
                        val arg = if (space >= 0) line.substring(space + 1).trim() else ""
                        when (cmd) {
                            "USER" -> reply(writer, "331 Password required.")
                            "PASS" -> reply(writer, "230 Logged in.")
                            "SYST" -> reply(writer, "215 UNIX Type: L8")
                            "FEAT" -> {
                                writer.write(
                                    "211-Features:\r\n PASV\r\n EPSV\r\n SIZE\r\n REST STREAM\r\n UTF8\r\n211 End.\r\n"
                                )
                                writer.flush()
                            }
                            "OPTS", "TYPE" -> reply(writer, "200 OK.")
                            "PWD" -> reply(writer, "257 \"/\" is the current directory.")
                            "REST" -> {
                                restOffset = arg.toLongOrNull() ?: 0L
                                reply(writer, "350 Restart position accepted ($restOffset).")
                            }
                            "SIZE" -> {
                                val data = tree.files[normalize(arg)]
                                if (data != null) reply(writer, "213 ${data.size}") else reply(writer, "550 Not found.")
                            }
                            "PASV" -> handlePassive(writer, extended = false)
                            "EPSV" -> handlePassive(writer, extended = true)
                            "LIST" -> {
                                val payload = listing(listPath(arg)).toByteArray(Charsets.UTF_8)
                                sendData(writer, payload)
                            }
                            "RETR" -> {
                                val data = tree.files[normalize(arg)]
                                val offset = restOffset
                                restOffset = 0L
                                if (data == null || offset < 0 || offset > data.size) {
                                    reply(writer, "550 Could not open file.")
                                } else {
                                    sendData(writer, data.copyOfRange(offset.toInt(), data.size))
                                }
                            }
                            "QUIT" -> {
                                reply(writer, "221 Goodbye.")
                                return
                            }
                            else -> reply(writer, "502 Command not implemented: $cmd")
                        }
                    }
                }
            } catch (_: Exception) {
                // The control socket was closed during teardown.
            }
        }

        private fun reply(writer: BufferedWriter, text: String) {
            writer.write(text)
            writer.write("\r\n")
            writer.flush()
        }

        private fun handlePassive(writer: BufferedWriter, extended: Boolean) {
            val attempt = passiveAttempts.incrementAndGet()
            runCatching { passiveListener?.close() }
            passiveListener = null
            if (!extended && rejectPasv) {
                reply(writer, "502 PASV is not available.")
                return
            }
            if (failPassive(attempt)) {
                // Advertise a port that is already closed: the client's data connect
                // fails immediately instead of waiting for the 15 s timeout.
                val probe = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
                val deadPort = probe.localPort
                probe.close()
                replyPassive(writer, extended, deadPort)
                return
            }
            val listener = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
            passiveListener = listener
            replyPassive(writer, extended, listener.localPort)
        }

        private fun replyPassive(writer: BufferedWriter, extended: Boolean, port: Int) {
            if (extended) {
                reply(writer, "229 Entering Extended Passive Mode (|||$port|).")
            } else {
                reply(writer, "227 Entering Passive Mode (127,0,0,1,${port / 256},${port % 256}).")
            }
        }

        private fun sendData(writer: BufferedWriter, payload: ByteArray) {
            val listener = passiveListener
            passiveListener = null
            if (listener == null) {
                reply(writer, "425 Use PASV or EPSV first.")
                return
            }
            try {
                reply(writer, "150 Opening data connection.")
                listener.soTimeout = 5_000
                listener.accept().use { data ->
                    data.getOutputStream().apply {
                        write(payload)
                        flush()
                    }
                }
                reply(writer, "226 Transfer complete.")
            } catch (_: Exception) {
                runCatching { reply(writer, "425 Could not open data connection.") }
            } finally {
                runCatching { listener.close() }
            }
        }

        private fun listing(path: String): String {
            val children = tree.directories[path] ?: return ""
            val builder = StringBuilder()
            for (child in children) {
                val full = if (path == "/") "/$child" else "$path/$child"
                val data = tree.files[full]
                if (data != null) {
                    builder.append("-rw-r--r-- 1 owner group ${data.size} Jan 01 12:00 $child\r\n")
                } else {
                    builder.append("drwxr-xr-x 2 owner group 4096 Jan 01 12:00 $child\r\n")
                }
            }
            return builder.toString()
        }

        private fun normalize(path: String): String {
            val trimmed = path.trim()
            val absolute = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            return if (absolute.length > 1) absolute.trimEnd('/') else "/"
        }

        private fun listPath(arg: String): String {
            var text = arg.trim()
            while (text.startsWith("-")) {
                val space = text.indexOf(' ')
                if (space < 0) return "/"
                text = text.substring(space + 1).trim()
            }
            return if (text.isEmpty()) "/" else normalize(text)
        }
    }

    private fun passiveCommands(server: FaultyPassiveFtpServer): List<String> =
        server.commands.filter {
            val command = it.substringBefore(' ').uppercase()
            command == "PASV" || command == "EPSV"
        }

    @Test
    fun folderDownloadRetriesDroppedPassiveHandshake() {
        val tree = fixtureTree()
        val localRoot = newDir("powerftp-passive-folder")
        val server = FaultyPassiveFtpServer(tree, failPassive = { attempt -> attempt <= 2 }).start()
        try {
            val client = FtpClient(testSite(server.port))
            client.open()
            try {
                val progress = ArrayList<Long>()
                val items = ArrayList<String>()
                client.downloadDirectory("/pos", FileLocalFs(localRoot, localRoot), { progress.add(it) }, { items.add(it) })

                assertArrayEquals(tree.files.getValue("/pos/index.php"), File(localRoot, "index.php").readBytes())
                assertArrayEquals(tree.files.getValue("/pos/assets/app.js"), File(localRoot, "assets/app.js").readBytes())
                assertArrayEquals(tree.files.getValue("/pos/assets/style.css"), File(localRoot, "assets/style.css").readBytes())
                assertArrayEquals(tree.files.getValue("/pos/sub/data.bin"), File(localRoot, "sub/data.bin").readBytes())
                assertEquals(setOf("index.php", "app.js", "style.css", "data.bin"), items.toSet())
                assertEquals(tree.files.values.sumOf { it.size.toLong() }, progress.sum())
                assertEquals(listOf("PASV", "EPSV", "PASV"), passiveCommands(server).take(3))
            } finally {
                client.close()
            }
        } finally {
            server.close()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun passiveRetryIsBoundedAndReportsSocketDetail() {
        val tree = fixtureTree()
        val localRoot = newDir("powerftp-passive-error")
        val server = FaultyPassiveFtpServer(tree, failPassive = { true }).start()
        try {
            val client = FtpClient(testSite(server.port))
            client.open()
            try {
                val error = assertThrows(FtpException::class.java) {
                    client.downloadFile("/pos/index.php", FileLocalFs(localRoot, localRoot), "index.php") { }
                }
                val message = error.message.orEmpty()
                assertTrue("unexpected error text: $message",
                    message.startsWith("Could not open a passive data connection: "))
                assertTrue("error should name the endpoint: $message", message.contains("127.0.0.1:"))
                assertTrue("error should carry the socket failure: $message",
                    message.contains("refused", ignoreCase = true))
                assertFalse("failed transfer must not create the destination", File(localRoot, "index.php").exists())
                assertEquals(
                    listOf("PASV", "EPSV", "PASV", "EPSV", "PASV"),
                    passiveCommands(server)
                )
            } finally {
                client.close()
            }
        } finally {
            server.close()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun rejectedPasvFallsBackToEpsv() {
        val tree = fixtureTree()
        val localRoot = newDir("powerftp-passive-reject")
        val server = FaultyPassiveFtpServer(tree, rejectPasv = true).start()
        try {
            val client = FtpClient(testSite(server.port))
            client.open()
            try {
                client.downloadFile("/pos/index.php", FileLocalFs(localRoot, localRoot), "index.php") { }
                assertArrayEquals(tree.files.getValue("/pos/index.php"), File(localRoot, "index.php").readBytes())
                assertEquals(listOf("PASV", "EPSV"), passiveCommands(server))
            } finally {
                client.close()
            }
        } finally {
            server.close()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun passiveRetryKeepsPartialDownloadResume() {
        val tree = fixtureTree()
        val payload = tree.files.getValue("/pos/sub/data.bin")
        val localRoot = newDir("powerftp-passive-resume")
        val partial = 1_234
        File(localRoot, "data.bin.pftmp").writeBytes(payload.copyOfRange(0, partial))
        val server = FaultyPassiveFtpServer(tree, failPassive = { attempt -> attempt <= 2 }).start()
        try {
            val client = FtpClient(testSite(server.port))
            client.open()
            try {
                val progress = ArrayList<Long>()
                client.downloadFile("/pos/sub/data.bin", FileLocalFs(localRoot, localRoot), "data.bin") { progress.add(it) }
                assertArrayEquals(payload, File(localRoot, "data.bin").readBytes())
                assertFalse("completed download should remove the partial file", File(localRoot, "data.bin.pftmp").exists())
                assertEquals(partial.toLong(), progress.first())
                assertEquals(payload.size.toLong(), progress.sum())
                assertTrue("download should resume with REST $partial", server.commands.contains("REST $partial"))
                assertTrue(server.commands.contains("RETR /pos/sub/data.bin"))
            } finally {
                client.close()
            }
        } finally {
            server.close()
            localRoot.deleteRecursively()
        }
    }
}
