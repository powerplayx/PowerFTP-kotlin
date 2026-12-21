package com.powerftp.kotlin.core

import java.io.InputStream
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FtpIntegrationTest {
    private fun newDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun freePort(): Int {
        val socket = ServerSocket(0)
        try { return socket.localPort } finally { socket.close() }
    }

    private fun testSite(port: Int, ftps: Boolean): SiteProfile = SiteProfile(
        id = "test",
        name = "Test server",
        host = "127.0.0.1",
        port = port,
        protocol = if (ftps) "ftps" else "ftp",
        username = "test",
        password = "secret",
        passiveMode = true,
        trustInvalidCertificate = ftps
    )

    private fun startServer(
        root: File,
        tls: TlsIdentity? = null,
        received: MutableList<String>? = null,
        clientsChanged: ((Int) -> Unit)? = null
    ): Pair<FtpServer, Int> {
        val port = freePort()
        val server = FtpServer(
            root,
            "test",
            "secret",
            tls,
            { file -> received?.add(file.name) },
            { clients -> clientsChanged?.invoke(clients) }
        )
        server.start(port)
        return server to port
    }

    private fun awaitJobs(queue: TransferQueue, count: Int, timeoutMs: Long = 15_000): List<TransferJob> {
        val deadline = System.currentTimeMillis() + timeoutMs
        var jobs = emptyList<TransferJob>()
        while (System.currentTimeMillis() < deadline) {
            jobs = queue.jobs.value
            if (jobs.size == count && jobs.all {
                    it.status == TransferStatus.COMPLETED ||
                        it.status == TransferStatus.FAILED ||
                        it.status == TransferStatus.CANCELED
                }
            ) return jobs
            Thread.sleep(50)
        }
        return jobs
    }

    private fun plainRoundTrip(ftps: Boolean) {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        val downloadRoot = newDir("powerftp-download")
        File(serverRoot, "incoming").mkdirs()
        File(serverRoot, "readme.txt").writeText("hello from server\n")
        File(serverRoot, "incoming/existing.txt").writeText("existing\n")
        File(localRoot, "upload me.txt").writeText("hello from the client\n")
        val received = CopyOnWriteArrayList<String>()
        val tlsDir = newDir("powerftp-tls")
        val tls = if (ftps) TlsIdentityStore.loadOrCreate(tlsDir) else null
        val (server, port) = startServer(serverRoot, tls, received)
        try {
            val site = testSite(port, ftps)
            val client = FtpClient(site)
            client.open()
            try {
                val rootEntries = client.list("/").associateBy { it.name }
                assertTrue(rootEntries.containsKey("readme.txt"))
                assertTrue(rootEntries.containsKey("incoming"))
                assertTrue(rootEntries["incoming"]!!.isDirectory)
                assertFalse(rootEntries["readme.txt"]!!.isDirectory)
            } finally {
                client.close()
            }

            val localFs = FileLocalFs(localRoot, localRoot)
            val targetFs = FileLocalFs(downloadRoot, downloadRoot)
            val client2 = FtpClient(site)
            client2.open()
            try {
                client2.uploadFile(localFs, "upload me.txt", "/incoming/uploaded.txt") { }
                assertEquals("hello from the client\n", File(serverRoot, "incoming/uploaded.txt").readText())
                val receivedDeadline = System.currentTimeMillis() + 2_000
                while (!received.contains("uploaded.txt") && System.currentTimeMillis() < receivedDeadline) {
                    Thread.sleep(20)
                }
                assertTrue(received.contains("uploaded.txt"))

                client2.downloadFile("/readme.txt", targetFs, "readme.txt") { }
                assertEquals("hello from server\n", File(downloadRoot, "readme.txt").readText())

                client2.makeDirectory("/new folder")
                assertTrue(File(serverRoot, "new folder").isDirectory)
                client2.rename("/", "new folder", "renamed")
                assertFalse(File(serverRoot, "new folder").exists())
                assertTrue(File(serverRoot, "renamed").isDirectory)
                client2.removeDirectory("/renamed")
                assertFalse(File(serverRoot, "renamed").exists())

                // Recursive upload of a folder tree.
                val design = File(localRoot, "Design assets")
                File(design, "css").mkdirs()
                File(design, "index.html").writeText("<html></html>")
                File(design, "css/site.css").writeText("body{}")
                val items = ArrayList<String>()
                client2.uploadDirectory(localFs.childDirectory("Design assets"), "/incoming/Design assets/", { }, { items.add(it) })
                assertEquals("<html></html>", File(serverRoot, "incoming/Design assets/index.html").readText())
                assertEquals("body{}", File(serverRoot, "incoming/Design assets/css/site.css").readText())
                assertTrue(items.contains("index.html"))
                val afterUpload = client2.list("/incoming/Design assets/").associateBy { it.name }
                assertTrue(afterUpload["css"]!!.isDirectory)
                assertEquals(13L, afterUpload["index.html"]!!.size)

                // Recursive download of the same tree into another local folder.
                val downloadDesign = File(downloadRoot, "Design assets")
                downloadDesign.mkdirs()
                client2.downloadDirectory("/incoming/Design assets/", targetFs.childDirectory("Design assets"), { }, { })
                assertEquals("<html></html>", File(downloadDesign, "index.html").readText())
                assertEquals("body{}", File(downloadDesign, "css/site.css").readText())

                // Recursive delete removes the folder from the server.
                client2.deleteRemoteDirectoryRecursive("/incoming/Design assets/")
                assertFalse(File(serverRoot, "incoming/Design assets").exists())
                val incomingAfter = client2.list("/incoming/").associateBy { it.name }
                assertFalse(incomingAfter.containsKey("Design assets"))
                assertTrue(incomingAfter.containsKey("existing.txt"))
            } finally {
                client2.close()
            }
        } finally {
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
            downloadRoot.deleteRecursively()
            tlsDir.deleteRecursively()
        }
    }

    @Test
    fun plainFtpRoundTrip() = plainRoundTrip(false)

    @Test
    fun explicitFtpsRoundTrip() = plainRoundTrip(true)

    @Test
    fun remoteRenameUsesEnteredNameForFoldersAndFiles() {
        val serverRoot = newDir("powerftp-server")
        File(serverRoot, "old folder").mkdirs()
        File(serverRoot, "old folder/inside.txt").writeText("keep me\n")
        File(serverRoot, "old.txt").writeText("rename me\n")
        val (server, port) = startServer(serverRoot)
        try {
            val client = FtpClient(testSite(port, ftps = false))
            client.open()
            try {
                client.rename("/", "old folder", "new folder")
                assertTrue(File(serverRoot, "new folder/inside.txt").isFile)
                assertFalse(File(serverRoot, "old folder").exists())
                assertTrue(client.list("/new folder/").any { it.name == "inside.txt" })

                client.rename("/", "old.txt", "new.txt")
                assertTrue(File(serverRoot, "new.txt").isFile)
                assertFalse(File(serverRoot, "old.txt").exists())
                assertTrue(client.list("/").any { it.name == "new.txt" })
            } finally {
                client.close()
            }
        } finally {
            server.stop()
            serverRoot.deleteRecursively()
        }
    }

    @Test
    fun reopenRestoresListingAfterControlConnectionDrops() {
        val serverRoot = newDir("powerftp-server")
        File(serverRoot, "readme.txt").writeText("hello\n")
        val port = freePort()
        val first = FtpServer(serverRoot, "test", "secret", null)
        first.start(port)
        val client = FtpClient(testSite(port, ftps = false))
        try {
            client.open()
            assertTrue(client.list("/").any { it.name == "readme.txt" })
            first.stop()
            assertThrows(FtpException::class.java) { client.list("/") }

            val second = FtpServer(serverRoot, "test", "secret", null)
            second.start(port)
            try {
                client.open()
                assertTrue(client.list("/").any { it.name == "readme.txt" })
            } finally {
                second.stop()
            }
        } finally {
            first.stop()
            client.close()
            serverRoot.deleteRecursively()
        }
    }

    @Test
    fun rejectsWrongPasswordAndPlainClientAgainstTlsServer() {
        val serverRoot = newDir("powerftp-server")
        val tlsDir = newDir("powerftp-tls")
        val tls = TlsIdentityStore.loadOrCreate(tlsDir)
        val (server, port) = startServer(serverRoot, tls)
        try {
            val wrong = FtpClient(testSite(port, true).copy(password = "wrong"))
            val error = assertThrows(FtpException::class.java) { wrong.open() }
            assertTrue(error.message!!.contains("Login failed"))
            wrong.close()

            val plain = FtpClient(testSite(port, false).copy(trustInvalidCertificate = true))
            val plainError = assertThrows(FtpException::class.java) { plain.open() }
            assertTrue(plainError.message!!.contains("Login failed") || plainError.message!!.contains("TLS"))
            plain.close()
        } finally {
            server.stop()
            serverRoot.deleteRecursively()
            tlsDir.deleteRecursively()
        }
    }

    @Test
    fun stoppingServerWithIdleClientReturnsPromptly() {
        listOf(false, true).forEach { ftps ->
            val serverRoot = newDir("powerftp-server")
            val tlsDir = newDir("powerftp-tls")
            val tls = if (ftps) TlsIdentityStore.loadOrCreate(tlsDir) else null
            val (server, port) = startServer(serverRoot, tls)
            val client = FtpClient(testSite(port, ftps))
            try {
                client.open()
                val stopper = Thread({ server.stop() }, "test-server-stop").apply {
                    isDaemon = true
                    start()
                }
                stopper.join(3_000)
                assertFalse(
                    "server.stop() should not wait for an idle client (ftps=$ftps)",
                    stopper.isAlive
                )
            } finally {
                runCatching { client.close() }
                runCatching { server.stop() }
                serverRoot.deleteRecursively()
                tlsDir.deleteRecursively()
            }
        }
    }

    @Test
    fun reportsActiveTransferActivityForUpload() {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        File(localRoot, "activity.bin").writeBytes(ByteArray(2 * 1024 * 1024))
        val snapshots = CopyOnWriteArrayList<List<ServeTransfer>>()
        val port = freePort()
        val server = FtpServer(
            serverRoot,
            "test",
            "secret",
            null,
            {},
            {},
            { transfers -> snapshots.add(transfers) }
        )
        server.start(port)
        val client = FtpClient(testSite(port, false))
        try {
            client.open()
            client.uploadFile(FileLocalFs(localRoot, localRoot), "activity.bin", "/activity.bin") { }
            assertTrue(File(serverRoot, "activity.bin").isFile)
            val active = snapshots.firstOrNull { transfers ->
                transfers.any { it.isUpload && it.name == "activity.bin" }
            }
            assertNotNull(active)
            assertEquals("127.0.0.1", active!!.first { it.name == "activity.bin" }.clientAddress)
            val deadline = System.currentTimeMillis() + 2_000
            while (System.currentTimeMillis() < deadline && snapshots.lastOrNull()?.isNotEmpty() == true) {
                Thread.sleep(20)
            }
            assertTrue("transfer activity should clear when the upload finishes", snapshots.lastOrNull()?.isEmpty() == true)
        } finally {
            client.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun transferQueueUploadsAndDownloadsConcurrently() {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        val downloadRoot = newDir("powerftp-download")
        File(serverRoot, "incoming").mkdirs()
        File(serverRoot, "incoming/download.txt").writeText("server payload")
        File(localRoot, "queue.txt").writeText("queued payload")
        val (server, port) = startServer(serverRoot)
        val queue = TransferQueue()
        try {
            val site = testSite(port, false)
            val sourceFs = FileLocalFs(localRoot, localRoot)
            val targetFs = FileLocalFs(downloadRoot, downloadRoot)
            val upload = queue.enqueueUploadFile(sourceFs, "queue.txt", "/incoming/", 14, site)
            val download = queue.enqueueDownloadFile("/incoming/", "download.txt", targetFs, 14, site)
            assertEquals(TransferKind.UPLOAD_FILE, upload.kind)
            assertEquals(TransferStatus.QUEUED, upload.status)
            assertEquals(TransferKind.DOWNLOAD_FILE, download.kind)
            val deadline = System.currentTimeMillis() + 15_000
            var jobs: List<TransferJob> = emptyList()
            while (System.currentTimeMillis() < deadline) {
                jobs = queue.jobs.value
                if (jobs.size == 2 && jobs.all { it.status == TransferStatus.COMPLETED || it.status == TransferStatus.FAILED || it.status == TransferStatus.CANCELED }) break
                Thread.sleep(50)
            }
            assertEquals(2, jobs.size)
            assertEquals("uploaded: ${jobs.firstOrNull()?.error}", TransferStatus.COMPLETED, jobs[0].status)
            assertEquals("downloaded: ${jobs.getOrNull(1)?.error}", TransferStatus.COMPLETED, jobs[1].status)
            assertEquals(14L, jobs[0].bytesDone)
            assertEquals(14L, jobs[1].bytesDone)
            assertEquals("queued payload", File(serverRoot, "incoming/queue.txt").readText())
            assertEquals("server payload", File(downloadRoot, "download.txt").readText())
            assertNotNull(jobs[0].finishedAt.takeIf { it > 0 })
            jobs.forEach {
                assertEquals(1, it.totalFiles)
                assertEquals(1, it.filesDone)
                assertTrue(it.fileCountKnown)
            }
            assertEquals(2, transferBatchProgress(jobs)?.totalFiles ?: -1)
            assertEquals(2, transferBatchProgress(jobs)?.filesDone ?: -1)
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
            downloadRoot.deleteRecursively()
        }
    }

    @Test
    fun queueRunsTwoFileTransfersConcurrently() {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        File(localRoot, "a.bin").writeText("a")
        File(localRoot, "b.bin").writeText("b")
        val barrier = CyclicBarrier(2)
        val sourceFs = BarrierLocalFs(
            FileLocalFs(localRoot, localRoot),
            barrier,
            waitForInput = setOf("a.bin", "b.bin")
        )
        val (server, port) = startServer(serverRoot)
        val queue = TransferQueue()
        try {
            val site = testSite(port, false)
            queue.enqueueUploadFile(sourceFs, "a.bin", "/", 1, site)
            queue.enqueueUploadFile(sourceFs, "b.bin", "/", 1, site)
            val jobs = awaitJobs(queue, 2)
            assertEquals(2, jobs.size)
            assertTrue(
                "two upload jobs should finish: ${jobs.map { it.status to it.error }}",
                jobs.all { it.status == TransferStatus.COMPLETED }
            )
            assertEquals("a", File(serverRoot, "a.bin").readText())
            assertEquals("b", File(serverRoot, "b.bin").readText())
            jobs.forEach {
                assertEquals(1, it.totalFiles)
                assertEquals(1, it.filesDone)
                assertTrue(it.fileCountKnown)
            }
            assertEquals(2, transferBatchProgress(jobs)?.totalFiles ?: -1)
            assertEquals(2, transferBatchProgress(jobs)?.filesDone ?: -1)
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun queueSignalsIdleOnceAfterParallelBatch() {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        File(localRoot, "a.bin").writeText("a")
        File(localRoot, "b.bin").writeText("b")
        val (server, port) = startServer(serverRoot)
        val queue = TransferQueue()
        val idle = AtomicInteger(0)
        try {
            queue.onIdle = { idle.incrementAndGet() }
            val site = testSite(port, false)
            val sourceFs = FileLocalFs(localRoot, localRoot)
            queue.enqueueUploadFile(sourceFs, "a.bin", "/", 1, site)
            queue.enqueueUploadFile(sourceFs, "b.bin", "/", 1, site)
            val jobs = awaitJobs(queue, 2)
            assertTrue(
                "two upload jobs should finish: ${jobs.map { it.status to it.error }}",
                jobs.all { it.status == TransferStatus.COMPLETED }
            )
            val deadline = System.currentTimeMillis() + 5_000
            while (idle.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(20)
            Thread.sleep(100)
            assertEquals(1, idle.get())
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun queueReusesControlConnectionsAcrossFileJobs() {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        val count = 40
        repeat(count) { File(localRoot, "file_$it.txt").writeText("x") }
        val accepted = AtomicInteger(0)
        var previous = 0
        val countLock = Any()
        val (server, port) = startServer(serverRoot, clientsChanged = { clients ->
            synchronized(countLock) {
                if (clients > previous) accepted.addAndGet(clients - previous)
                previous = clients
            }
        })
        val queue = TransferQueue()
        try {
            val site = testSite(port, false)
            val sourceFs = FileLocalFs(localRoot, localRoot)
            repeat(count) { queue.enqueueUploadFile(sourceFs, "file_$it.txt", "/", 1, site) }
            val jobs = awaitJobs(queue, count)
            assertTrue(
                "all uploaded jobs should finish: ${jobs.map { it.status to it.error }}",
                jobs.all { it.status == TransferStatus.COMPLETED }
            )
            repeat(count) { assertEquals("x", File(serverRoot, "file_$it.txt").readText()) }
            assertTrue(
                "expected control-connection reuse, accepted ${accepted.get()} for $count jobs",
                accepted.get() < count / 2
            )
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun folderUploadsCopyTwoFilesConcurrently() {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        val folder = File(localRoot, "folder").apply { mkdirs() }
        File(folder, "a.bin").writeText("a")
        File(folder, "b.bin").writeText("b")
        File(folder, ".hidden.txt").writeText("hidden")
        val barrier = CyclicBarrier(2)
        val sourceFs = BarrierLocalFs(
            FileLocalFs(localRoot, localRoot),
            barrier,
            waitForInput = setOf("a.bin", "b.bin")
        )
        val (server, port) = startServer(serverRoot)
        val queue = TransferQueue()
        try {
            val site = testSite(port, false)
            queue.enqueueUploadDirectory(sourceFs, "folder", "/", site)
            val jobs = awaitJobs(queue, 1)
            assertEquals(1, jobs.size)
            assertEquals("upload failed: ${jobs.firstOrNull()?.error}", TransferStatus.COMPLETED, jobs[0].status)
            assertEquals("a", File(serverRoot, "folder/a.bin").readText())
            assertEquals("b", File(serverRoot, "folder/b.bin").readText())
            assertEquals("hidden", File(serverRoot, "folder/.hidden.txt").readText())
            assertEquals(3, jobs[0].totalFiles)
            assertEquals(3, jobs[0].filesDone)
            assertTrue(jobs[0].fileCountKnown)
            assertEquals(0, transferBatchProgress(jobs)?.remainingFiles ?: -1)
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun folderDownloadCopiesHiddenFilesAndUsesTwoWorkers() {
        val serverRoot = newDir("powerftp-server")
        val downloadRoot = newDir("powerftp-download")
        val remoteFolder = File(serverRoot, "folder").apply { mkdirs() }
        File(remoteFolder, "a.txt").writeText("visible")
        File(remoteFolder, ".hidden.txt").writeText("hidden")
        val barrier = CyclicBarrier(2)
        val targetFs = BarrierLocalFs(
            FileLocalFs(downloadRoot, downloadRoot),
            barrier,
            waitForOutput = setOf("a.txt", ".hidden.txt")
        )
        val (server, port) = startServer(serverRoot)
        val queue = TransferQueue()
        try {
            val site = testSite(port, false)
            queue.enqueueDownloadDirectory("/", "folder", targetFs, site)
            val jobs = awaitJobs(queue, 1)
            assertEquals(1, jobs.size)
            assertEquals("download failed: ${jobs.firstOrNull()?.error}", TransferStatus.COMPLETED, jobs[0].status)
            assertEquals("visible", File(downloadRoot, "folder/a.txt").readText())
            assertEquals("hidden", File(downloadRoot, "folder/.hidden.txt").readText())
            assertEquals(2, jobs[0].totalFiles)
            assertEquals(2, jobs[0].filesDone)
            assertTrue(jobs[0].fileCountKnown)
            assertEquals(0, transferBatchProgress(jobs)?.remainingFiles ?: -1)
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            downloadRoot.deleteRecursively()
        }
    }

    @Test
    fun hiddenRemoteFilesAreListedAndDeleted() {
        val serverRoot = newDir("powerftp-server")
        File(serverRoot, "visible.txt").writeText("visible")
        File(serverRoot, ".hidden.txt").writeText("hidden")
        val nested = File(serverRoot, "nested").apply { mkdirs() }
        File(nested, "visible.txt").writeText("visible")
        File(nested, ".hidden-dir").mkdirs()
        File(nested, ".hidden-dir/.htaccess").writeText("hidden")
        val (server, port) = startServer(serverRoot)
        val client = FtpClient(testSite(port, false))
        try {
            client.open()
            val defaultListing = client.list("/")
            assertFalse(defaultListing.any { it.name.startsWith(".") })
            val all = client.list("/", includeHidden = true)
            assertTrue(all.any { it.name == ".hidden.txt" && it.isHidden && !it.isDirectory })
            val nestedListing = client.list("/nested", includeHidden = true)
            assertTrue(nestedListing.any { it.name == ".hidden-dir" && it.isHidden && it.isDirectory })
            val failures = client.deleteRemoteDirectoryRecursive("/nested")
            assertTrue("delete failures: $failures", failures.isEmpty())
            assertFalse(nested.exists())
        } finally {
            client.close()
            server.stop()
            serverRoot.deleteRecursively()
        }
    }

    @Test
    fun failedTransferRecordsAnErrorAndCanBeRetried() {
        val serverRoot = newDir("powerftp-server")
        val localRoot = newDir("powerftp-local")
        File(localRoot, "missing-remote.txt").writeText("payload")
        val (server, port) = startServer(serverRoot)
        val queue = TransferQueue()
        try {
            val site = testSite(port, false)
            val sourceFs = FileLocalFs(localRoot, localRoot)
            queue.enqueueUploadFile(sourceFs, "missing-remote.txt", "/does-not-exist/", 7, site)
            val deadline = System.currentTimeMillis() + 15_000
            var job: TransferJob? = null
            while (System.currentTimeMillis() < deadline) {
                job = queue.jobs.value.firstOrNull()
                if (job != null && job.status != TransferStatus.QUEUED && job.status != TransferStatus.RUNNING) break
                Thread.sleep(50)
            }
            assertEquals(TransferStatus.FAILED, job?.status)
            assertTrue(job!!.error.isNotBlank())
            // Create the destination and retry the failed job; it should now succeed.
            File(serverRoot, "does-not-exist").mkdirs()
            assertEquals(1, queue.retryFailed())
            val retryDeadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < retryDeadline) {
                job = queue.jobs.value.firstOrNull()
                if (job?.status == TransferStatus.COMPLETED || job?.status == TransferStatus.FAILED) break
                Thread.sleep(50)
            }
            assertEquals(TransferStatus.COMPLETED, job?.status)
            assertEquals("payload", File(serverRoot, "does-not-exist/missing-remote.txt").readText())
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }
}

/**
 * Test local store that forces two file operations to meet at a barrier. A sequential
 * queue or folder transfer times out instead of reaching the barrier.
 */
private class BarrierLocalFs(
    private val delegate: LocalFs,
    private val barrier: CyclicBarrier,
    private val waitForInput: Set<String> = emptySet(),
    private val waitForOutput: Set<String> = emptySet()
) : LocalFs {
    override val location get() = delegate.location
    override val displayPath get() = delegate.displayPath
    override val fileDirectory get() = delegate.fileDirectory

    override fun listEntries(): List<FileEntry> = delegate.listEntries()

    override fun openInput(name: String): InputStream {
        if (name in waitForInput) barrier.await(5, TimeUnit.SECONDS)
        return delegate.openInput(name)
    }

    override fun openWrite(name: String): LocalWriteHandle {
        if (name in waitForOutput) barrier.await(5, TimeUnit.SECONDS)
        return delegate.openWrite(name)
    }

    override fun createDirectory(name: String) = delegate.createDirectory(name)

    override fun deleteEntry(name: String, recursive: Boolean) = delegate.deleteEntry(name, recursive)

    override fun renameEntry(oldName: String, newName: String) = delegate.renameEntry(oldName, newName)

    override fun childDirectory(name: String): LocalFs =
        BarrierLocalFs(delegate.childDirectory(name), barrier, waitForInput, waitForOutput)

    override fun parentDirectory(): LocalFs? =
        delegate.parentDirectory()?.let { BarrierLocalFs(it, barrier, waitForInput, waitForOutput) }
}
