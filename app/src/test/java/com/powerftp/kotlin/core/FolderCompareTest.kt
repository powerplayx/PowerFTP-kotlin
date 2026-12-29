package com.powerftp.kotlin.core

import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderCompareTest {
    private fun newDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun freePort(): Int {
        val socket = ServerSocket(0)
        try { return socket.localPort } finally { socket.close() }
    }

    private fun write(base: File, relative: String, text: String) {
        val file = File(base, relative)
        file.parentFile?.mkdirs()
        file.writeBytes(text.toByteArray())
    }

    @Test
    fun scannerReportsEveryDifferenceCategoryAndPlansSafeSync() {
        val work = newDir("powerftp-compare")
        val localRoot = File(work, "local").apply { mkdirs() }
        val remoteRoot = File(work, "remote").apply { mkdirs() }
        val port = freePort()
        try {
            write(localRoot, "same.txt", "same")
            write(remoteRoot, "same.txt", "same")
            write(localRoot, "local-only.txt", "only local")
            write(remoteRoot, "remote-only.txt", "only remote")
            write(localRoot, "local-newer.txt", "local content is longer")
            write(remoteRoot, "local-newer.txt", "old")
            write(localRoot, "remote-newer.txt", "old")
            write(remoteRoot, "remote-newer.txt", "remote content is longer")
            write(localRoot, "sub/nested-local.txt", "nested local")
            File(localRoot, "local-empty-dir").mkdirs()
            write(remoteRoot, "remote-only-dir/child.txt", "remote child")
            File(localRoot, "conflict").mkdirs()
            write(remoteRoot, "conflict", "remote file")
            write(localRoot, "ignored.pftmp", "download temp")
            write(remoteRoot, ".ignored.powerftp-1234-00000001.part", "upload part")

            val server = FtpServer(remoteRoot, "compare-user", "compare-pass", null)
            server.start(port)
            try {
                val site = SiteProfile(
                    host = "127.0.0.1",
                    port = port,
                    username = "compare-user",
                    password = "compare-pass",
                    passiveMode = true
                )
                val scanner = FolderCompareScanner(FileLocalFs(localRoot, localRoot), "/", site)
                var lastProgress = 0
                val result = scanner.scan { lastProgress = it }
                assertTrue("scan reports progress", lastProgress > 0)
                assertEquals(1, result.sameCount)
                assertTrue(result.entries.none { it.relativePath == "same.txt" })
                assertFalse(result.entries.any { it.relativePath == "ignored.pftmp" })
                assertFalse(result.entries.any { it.relativePath.contains(".powerftp-") })
                fun entry(path: String) = result.entries.firstOrNull { it.relativePath == path }

                assertNotNull(entry("local-only.txt"))
                assertEquals(CompareStatus.LOCAL_ONLY, entry("local-only.txt")!!.status)
                assertEquals(CompareStatus.REMOTE_ONLY, entry("remote-only.txt")!!.status)
                assertEquals(CompareStatus.LOCAL_NEWER, entry("local-newer.txt")!!.status)
                assertEquals(CompareStatus.REMOTE_NEWER, entry("remote-newer.txt")!!.status)
                assertEquals(CompareStatus.LOCAL_ONLY, entry("sub/nested-local.txt")!!.status)
                assertEquals(CompareStatus.LOCAL_ONLY, entry("local-empty-dir")!!.status)
                assertTrue(entry("local-empty-dir")!!.localIsDirectory)
                assertEquals(CompareStatus.REMOTE_ONLY, entry("remote-only-dir/child.txt")!!.status)
                assertEquals(CompareStatus.TYPE_MISMATCH, entry("conflict")!!.status)

                val uploadPlan = buildComparePlan(result, CompareSyncDirection.UPLOAD, deleteExtras = false)
                assertEquals(4, uploadPlan.countKind(ComparePlanKind.UPLOAD_FILE))
                assertEquals(2, uploadPlan.countKind(ComparePlanKind.CREATE_REMOTE_DIR))
                assertEquals(0, uploadPlan.countKind(ComparePlanKind.DELETE_REMOTE))
                assertEquals(1, uploadPlan.conflictCount)
                assertTrue(uploadPlan.items.any { it.kind == ComparePlanKind.UPLOAD_FILE && it.relativePath == "remote-newer.txt" })

                val uploadMirror = buildComparePlan(result, CompareSyncDirection.UPLOAD, deleteExtras = true)
                assertEquals(2, uploadMirror.countKind(ComparePlanKind.DELETE_REMOTE))
                assertTrue(uploadMirror.items.any { it.kind == ComparePlanKind.DELETE_REMOTE && it.relativePath == "remote-only-dir" })
                assertFalse(uploadMirror.items.any { it.relativePath == "remote-only-dir/child.txt" })

                val downloadPlan = buildComparePlan(result, CompareSyncDirection.DOWNLOAD, deleteExtras = false)
                assertEquals(4, downloadPlan.countKind(ComparePlanKind.DOWNLOAD_FILE))
                assertEquals(1, downloadPlan.countKind(ComparePlanKind.CREATE_LOCAL_DIR))
                assertEquals(0, downloadPlan.countKind(ComparePlanKind.DELETE_LOCAL))
                assertEquals(1, downloadPlan.conflictCount)
                assertTrue(downloadPlan.items.any { it.kind == ComparePlanKind.DOWNLOAD_FILE && it.relativePath == "local-newer.txt" })

                val downloadMirror = buildComparePlan(result, CompareSyncDirection.DOWNLOAD, deleteExtras = true)
                assertEquals(3, downloadMirror.countKind(ComparePlanKind.DELETE_LOCAL))
                assertTrue(downloadMirror.items.any { it.kind == ComparePlanKind.DELETE_LOCAL && it.relativePath == "sub" })
                assertFalse(downloadMirror.items.any { it.relativePath == "sub/nested-local.txt" })
                assertTrue(downloadMirror.items.any { it.kind == ComparePlanKind.DELETE_LOCAL && it.relativePath == "local-only.txt" })
            } finally {
                server.stop()
            }
        } finally {
            work.deleteRecursively()
        }
    }

    @Test
    fun remoteDownloadPlanSanitizesLocalNamesSeparatelyFromRemotePath() {
        val result = FolderCompareResult(
            localRootLabel = "/local",
            remoteRoot = "/remote/",
            entries = listOf(
                FolderCompareEntry(
                    relativePath = "bad:name/file?.txt",
                    status = CompareStatus.REMOTE_ONLY,
                    remoteExists = true,
                    remoteSize = 3
                )
            ),
            totalCompared = 1,
            sameCount = 0
        )
        val plan = buildComparePlan(result, CompareSyncDirection.DOWNLOAD, deleteExtras = false)
        val item = plan.items.single()
        assertEquals(ComparePlanKind.DOWNLOAD_FILE, item.kind)
        assertEquals("bad:name/file?.txt", item.remoteRelativePath)
        assertEquals("bad_name/file_.txt", item.localRelativePath)
    }

    @Test
    fun typeConflictSkipsItsDescendantsInBothDirections() {
        val result = FolderCompareResult(
            localRootLabel = "/local",
            remoteRoot = "/remote/",
            entries = listOf(
                FolderCompareEntry(
                    relativePath = "conflict",
                    status = CompareStatus.TYPE_MISMATCH,
                    localExists = true,
                    remoteExists = true,
                    localIsDirectory = true
                ),
                FolderCompareEntry(
                    relativePath = "conflict/child.txt",
                    status = CompareStatus.LOCAL_ONLY,
                    localExists = true,
                    localSize = 5
                )
            ),
            totalCompared = 2,
            sameCount = 0
        )
        for (direction in CompareSyncDirection.values()) {
            val plan = buildComparePlan(result, direction, deleteExtras = true)
            assertEquals(1, plan.conflictCount)
            assertTrue("descendant under type conflict must not be planned", plan.items.isEmpty())
        }
    }

    @Test
    fun cancelledScanStopsBeforeOpeningAConnection() {
        val root = newDir("powerftp-compare-cancel")
        try {
            val site = SiteProfile(host = "127.0.0.1", port = 1)
            val scanner = FolderCompareScanner(FileLocalFs(root, root), "/", site)
            scanner.requestCancel()
            var reachedClient = false
            val throwingScanner = FolderCompareScanner(
                FileLocalFs(root, root),
                "/",
                site,
                clientFactory = { reachedClient = true; throw AssertionError("must not connect") }
            )
            throwingScanner.requestCancel()
            assertThrows(CompareCancelledException::class.java) { throwingScanner.scan() }
            assertFalse(reachedClient)
            assertThrows(CompareCancelledException::class.java) { scanner.scan() }
        } finally {
            root.deleteRecursively()
        }
    }
}
