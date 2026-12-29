package com.powerftp.kotlin.core

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.net.ServerSocket
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeIntegrationTest {
    private fun newDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun freePort(): Int {
        val socket = ServerSocket(0)
        try { return socket.localPort } finally { socket.close() }
    }

    private fun testSite(port: Int): SiteProfile = SiteProfile(
        id = "resume-test",
        name = "Resume test server",
        host = "127.0.0.1",
        port = port,
        protocol = "ftp",
        username = "test",
        password = "secret",
        passiveMode = true
    )

    private fun awaitJobs(queue: TransferQueue, count: Int, timeoutMs: Long): List<TransferJob> {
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
            Thread.sleep(30)
        }
        return jobs
    }

    private fun payload(size: Int): ByteArray =
        ByteArray(size) { index -> ((index * 31 + index / 257) and 0xff).toByte() }

    @Test
    fun uploadKeepsPartialPartAndResumesBeforeReplacingDestination() {
        val serverRoot = newDir("powerftp-resume-server")
        val localRoot = newDir("powerftp-resume-local")
        val original = payload(6 * 1024 * 1024)
        File(localRoot, "large.bin").writeBytes(original)
        File(serverRoot, "large.bin").writeBytes("old destination".toByteArray())
        val port = freePort()
        val server = FtpServer(serverRoot, "test", "secret", null)
        server.start(port)
        try {
            val site = testSite(port)
            val source = FileLocalFs(localRoot, localRoot)
            val sourceEntry = source.statEntry("large.bin")!!
            val partPath = uploadPartPath("/large.bin", sourceEntry.size, sourceEntry.modified)
            val partName = partPath.substringAfterLast('/')

            val first = FtpClient(site)
            first.open()
            try {
                assertThrows(FtpException::class.java) {
                    first.uploadFile(source, "large.bin", "/large.bin") { bytes ->
                        if (bytes > 0) first.cancel()
                    }
                }
            } finally {
                first.close()
            }
            val partFile = File(serverRoot, partName)
            assertTrue("partial upload should keep its fingerprinted part", partFile.isFile)
            val partialSize = awaitStablePartSize(partFile)
            assertTrue("partial upload should contain data", partialSize > 0)
            assertTrue("partial upload should be incomplete", partialSize < original.size)
            assertEquals("old destination", File(serverRoot, "large.bin").readText())

            val second = FtpClient(site)
            second.open()
            val progress = ArrayList<Long>()
            try {
                second.uploadFile(source, "large.bin", "/large.bin") { bytes -> progress.add(bytes) }
            } finally {
                second.close()
            }
            assertTrue("resumed upload should report its starting offset", progress.isNotEmpty())
            assertEquals(partialSize, progress.first())
            assertArrayEquals(original, File(serverRoot, "large.bin").readBytes())
            assertFalse("completed upload should remove the part", partFile.exists())
        } finally {
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    private fun awaitStablePartSize(file: File, timeoutMs: Long = 5_000): Long {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = -1L
        var stableSince = 0L
        while (System.currentTimeMillis() < deadline) {
            val size = if (file.isFile) file.length() else 0L
            val now = System.currentTimeMillis()
            if (size > 0 && size == last) {
                if (now - stableSince >= 150L) return size
            } else {
                last = size
                stableSince = now
            }
            Thread.sleep(20)
        }
        return last
    }

    @Test
    fun downloadKeepsPartialAndResumesToCompletedFile() {
        val serverRoot = newDir("powerftp-resume-server")
        val localRoot = newDir("powerftp-resume-download")
        val original = payload(6 * 1024 * 1024)
        File(serverRoot, "large.bin").writeBytes(original)
        val port = freePort()
        val server = FtpServer(serverRoot, "test", "secret", null)
        server.start(port)
        try {
            val site = testSite(port)
            val target = FileLocalFs(localRoot, localRoot)
            val partFile = File(localRoot, "large.bin.pftmp")

            val first = FtpClient(site)
            first.open()
            try {
                assertThrows(FtpException::class.java) {
                    first.downloadFile("/large.bin", target, "large.bin") { bytes ->
                        if (bytes > 0) first.cancel()
                    }
                }
            } finally {
                first.close()
            }
            assertFalse("incomplete download must not replace the destination", File(localRoot, "large.bin").exists())
            assertTrue("partial download should remain", partFile.isFile)
            val partialSize = partFile.length()
            assertTrue("partial download should contain data", partialSize > 0)
            assertTrue("partial download should be incomplete", partialSize < original.size)

            val second = FtpClient(site)
            second.open()
            val progress = ArrayList<Long>()
            try {
                second.downloadFile("/large.bin", target, "large.bin") { bytes -> progress.add(bytes) }
            } finally {
                second.close()
            }
            assertTrue("resumed download should report its starting offset", progress.isNotEmpty())
            assertEquals(partialSize, progress.first())
            assertArrayEquals(original, File(localRoot, "large.bin").readBytes())
            assertFalse("completed download should remove the partial file", partFile.exists())
        } finally {
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun fileStoreResumeOffsetUsesOnlyMatchingPartLength() {
        val root = newDir("powerftp-resume-local")
        try {
            val fs = FileLocalFs(root, root)
            File(root, "report.bin.pftmp").writeBytes(ByteArray(17))
            assertEquals(17L, fs.partialDownloadSize("report.bin"))
            assertEquals(17L, fs.resumableDownloadOffset("report.bin", 17))
            assertEquals(0L, fs.resumableDownloadOffset("report.bin", 16))
            assertFalse(FileLocalFs(root, root).openWrite("plain.txt").startOffset > 0)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun uploadPartNameAndTempNamesAreFingerprinted() {
        val first = uploadPartPath("/folder/report.pdf", 123, 456)
        val second = uploadPartPath("/folder/report.pdf", 123, 457)
        assertEquals("/folder/.report.pdf.powerftp-000000000000007b-00000000000001c8.part", first)
        assertTrue(first != second)
        assertTrue(isCompareTempName("large.bin.pftmp"))
        assertTrue(isCompareTempName(".large.bin.powerftp-000000000000007b-00000000000001c8.part"))
        assertTrue(isCompareTempName(".powerftp-upload-123.part"))
        assertFalse(isCompareTempName("report.pdf"))
        assertFalse(isCompareTempName("archive.part"))
        assertEquals("report.pdf", uploadPartOriginalName(first.substringAfterLast('/')))
        assertEquals(null, uploadPartOriginalName("report.pdf"))
    }

    @Test
    fun retryFailedQueueJobResumesTheKeptUploadPart() {
        val serverRoot = newDir("powerftp-resume-retry-server")
        val localRoot = newDir("powerftp-resume-retry-local")
        val original = payload(16 * 1024 * 1024)
        File(localRoot, "retry.bin").writeBytes(original)
        val port = freePort()
        val queue = TransferQueue()
        var server = FtpServer(serverRoot, "test", "secret", null)
        try {
            server.start(port)
            val site = testSite(port)
            val slowSource = SlowReadLocalFs(FileLocalFs(localRoot, localRoot), 30L)
            val entry = slowSource.statEntry("retry.bin")!!
            val partFile = File(serverRoot, uploadPartPath("/retry.bin", entry.size, entry.modified).substringAfterLast('/'))
            queue.enqueueUploadFile(slowSource, "retry.bin", "/", entry.size, site)

            val progressDeadline = System.currentTimeMillis() + 15_000
            var beforeStop = queue.jobs.value.firstOrNull()
            while (System.currentTimeMillis() < progressDeadline) {
                beforeStop = queue.jobs.value.firstOrNull()
                if (beforeStop != null && beforeStop.bytesDone >= 512 * 1024) break
                Thread.sleep(10)
            }
            assertTrue("upload should make progress before interruption: $beforeStop", (beforeStop?.bytesDone ?: 0) > 0)
            assertEquals(TransferStatus.RUNNING, beforeStop?.status)

            server.stop()
            val failedJobs = awaitJobs(queue, 1, 15_000)
            assertEquals("interrupted upload should fail", TransferStatus.FAILED, failedJobs.single().status)
            assertTrue("partial upload part should be kept", partFile.isFile)
            val keptSize = partFile.length()
            assertTrue("kept partial upload should contain data", keptSize > 0)
            assertTrue("kept partial upload should be incomplete", keptSize < original.size)

            server = FtpServer(serverRoot, "test", "secret", null)
            server.start(port)
            assertEquals(1, queue.retryFailed())
            val retriedJobs = awaitJobs(queue, 1, 30_000)
            val completed = retriedJobs.single()
            assertEquals("retry should finish: ${completed.error}", TransferStatus.COMPLETED, completed.status)
            assertEquals(original.size.toLong(), completed.bytesDone)
            assertArrayEquals(original, File(serverRoot, "retry.bin").readBytes())
            assertFalse("finished retry should remove its hidden part", partFile.exists())
        } finally {
            queue.close()
            server.stop()
            serverRoot.deleteRecursively()
            localRoot.deleteRecursively()
        }
    }

    @Test
    fun serverAdvertisesRestStreamInFeatures() {
        val serverRoot = newDir("powerftp-rest-feat")
        val port = freePort()
        val server = FtpServer(serverRoot, "test", "secret", null)
        server.start(port)
        try {
            Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 5_000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
                assertTrue(reader.readLine().startsWith("220 "))
                writer.write("FEAT\r\n")
                writer.flush()
                val feat = ArrayList<String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    feat.add(line)
                    if (line == "211 End") break
                }
                assertTrue("FEAT should advertise REST STREAM: $feat", feat.any { it.trim() == "REST STREAM" })
            }
        } finally {
            server.stop()
            serverRoot.deleteRecursively()
        }
    }
}

private class SlowReadLocalFs(
    private val delegate: LocalFs,
    private val delayMs: Long
) : LocalFs {
    override val location get() = delegate.location
    override val displayPath get() = delegate.displayPath
    override val fileDirectory get() = delegate.fileDirectory
    override val supportsResumableDownloads get() = delegate.supportsResumableDownloads
    override fun listEntries() = delegate.listEntries()
    override fun statEntry(name: String) = delegate.statEntry(name)
    override fun openInput(name: String): InputStream {
        val input = delegate.openInput(name)
        return object : FilterInputStream(input) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                Thread.sleep(delayMs)
                return super.read(buffer, offset, length)
            }

            override fun read(): Int {
                Thread.sleep(delayMs)
                return super.read()
            }
        }
    }
    override fun openWrite(name: String) = delegate.openWrite(name)
    override fun partialDownloadSize(name: String) = delegate.partialDownloadSize(name)
    override fun resumableDownloadOffset(name: String, desiredOffset: Long) =
        delegate.resumableDownloadOffset(name, desiredOffset)
    override fun openDownloadWrite(name: String, offset: Long) = delegate.openDownloadWrite(name, offset)
    override fun createDirectory(name: String) = delegate.createDirectory(name)
    override fun deleteEntry(name: String, recursive: Boolean) = delegate.deleteEntry(name, recursive)
    override fun renameEntry(oldName: String, newName: String) = delegate.renameEntry(oldName, newName)
    override fun childDirectory(name: String): LocalFs =
        SlowReadLocalFs(delegate.childDirectory(name), delayMs)
    override fun parentDirectory(): LocalFs? =
        delegate.parentDirectory()?.let { SlowReadLocalFs(it, delayMs) }
}
