package com.powerftp.kotlin.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FtpPathsTest {
    @Test
    fun normalizesRemoteDirectoriesAndFiles() {
        assertEquals("/", FtpPaths.normalizeRemoteDirectory(""))
        assertEquals("/", FtpPaths.normalizeRemoteDirectory("/../../"))
        assertEquals("/a/b/", FtpPaths.normalizeRemoteDirectory("\\a\\.\\c\\..\\b"))
        assertEquals("/a/b/c.txt", FtpPaths.normalizeRemoteFile("/a/b/../b/c.txt"))
        assertEquals("/a/file name.txt", FtpPaths.combineRemotePath("/a/", "file name.txt"))
        assertEquals("/a/sub/", FtpPaths.combineRemoteDirectory("/a/", "sub"))
        assertEquals("/a/", FtpPaths.getParentRemoteDirectory("/a/b/"))
        assertEquals("/", FtpPaths.getParentRemoteDirectory("/a/"))
        assertEquals("/", FtpPaths.getParentRemoteDirectory("/"))
        assertThrows(IllegalArgumentException::class.java) { FtpPaths.combineRemotePath("/", "bad/name") }
        assertFalse(FtpPaths.isValidRemoteName("bad\r\nDELE /x"))
        assertFalse(FtpPaths.isValidRemoteName(".."))
        assertTrue(FtpPaths.isValidRemoteName("normal name.txt"))
    }

    @Test
    fun sanitizesLocalNames() {
        assertEquals("report_2024.pdf", FtpPaths.sanitizeLocalFileName("report:2024.pdf"))
        assertEquals("_CON", FtpPaths.sanitizeLocalFileName("CON"))
        assertEquals("_", FtpPaths.sanitizeLocalFileName(""))
        assertEquals("plain.txt", FtpPaths.sanitizeLocalFileName("plain.txt  ..."))
    }

    @Test
    fun cleansHosts() {
        assertEquals("ftp.example.com", FtpPaths.cleanHost("ftp://ftp.example.com/"))
        assertEquals("203.0.113.10", FtpPaths.cleanHost(" 203.0.113.10 "))
        assertEquals("2001:db8::1", FtpPaths.cleanHost("[2001:db8::1]"))
        assertThrows(IllegalArgumentException::class.java) { FtpPaths.cleanHost("host:2121") }
        assertThrows(IllegalArgumentException::class.java) { FtpPaths.cleanHost("bad host") }
        assertThrows(IllegalArgumentException::class.java) { FtpPaths.cleanHost("") }
    }

    @Test
    fun rejectsDeviceStoragePathsAsRemoteFolder() {
        listOf(
            "/storage/emulated/0/",
            "/storage/emulated/0/Download/",
            "/sdcard/",
            "/mnt/sdcard/Download",
            "/storage/1234-ABCD/",
            "C:\\Users\\test",
            "storage/emulated/0"
        ).forEach { path ->
            assertTrue("expected rejection for $path", FtpPaths.remoteFolderInputError(path) != null)
        }
        listOf("/", "/Download/", "/incoming", "/storagex/foo", "/mnt/usb/", null, "").forEach { path ->
            assertNull("expected acceptance for $path", FtpPaths.remoteFolderInputError(path))
        }
        assertTrue(FtpPaths.remoteFolderInputError("/bad\r\npath") != null)
    }

    @Test
    fun sortsFoldersFirstAndAppliesOrder() {
        val entries = listOf(
            FileEntry("b.txt", false, 20, 2),
            FileEntry("folder", true, 0, 1),
            FileEntry("a.txt", false, 10, 3)
        )
        val byName = sortEntries(entries, SortOrder(SortField.NAME, true))
        assertEquals(listOf("folder", "a.txt", "b.txt"), byName.map { it.name })
        val bySize = sortEntries(entries, SortOrder(SortField.SIZE, false))
        assertEquals(listOf("folder", "b.txt", "a.txt"), bySize.map { it.name })
    }

    @Test
    fun filtersEntriesByCaseInsensitiveName() {
        val entries = listOf(
            FileEntry("logs", true),
            FileEntry("Report-2026.txt", false),
            FileEntry("draft.log", false),
            FileEntry("my report", false)
        )
        assertEquals(
            listOf("Report-2026.txt", "my report"),
            filterEntriesByName(entries, "  REPORT ").map { it.name }
        )
        assertEquals(listOf("logs", "draft.log"), filterEntriesByName(entries, "LO").map { it.name })
        assertEquals(entries, filterEntriesByName(entries, "   "))
    }

    @Test
    fun extractsFileExtensions() {
        assertEquals("txt", extractFileExtension("readme.txt"))
        assertEquals("TXT", extractFileExtension("readme.TXT"))
        assertEquals("gz", extractFileExtension("archive.tar.gz"))
        assertEquals("txt", extractFileExtension("readme.txt  ..."))
        assertEquals("", extractFileExtension(".bashrc"))
        assertEquals("", extractFileExtension("README"))
        assertEquals("", extractFileExtension("trailing."))
        assertEquals("", extractFileExtension(""))
        assertEquals("", FileEntry("folder", true).fileExtension)
        assertEquals("txt", FileEntry("readme.txt", false).fileExtension)
    }

    @Test
    fun sortsByFileExtensionWithNameTieBreak() {
        val entries = listOf(
            FileEntry("noext", false),
            FileEntry("b.txt", false),
            FileEntry("a.md", false),
            FileEntry("archive.tar.gz", false),
            FileEntry(".bashrc", false),
            FileEntry("folder", true)
        )
        val ascending = sortEntries(entries, SortOrder(SortField.EXTENSION, true))
        assertEquals(
            listOf("folder", ".bashrc", "noext", "archive.tar.gz", "a.md", "b.txt"),
            ascending.map { it.name }
        )
        val descending = sortEntries(entries, SortOrder(SortField.EXTENSION, false))
        assertEquals(
            listOf("folder", "b.txt", "a.md", "archive.tar.gz", ".bashrc", "noext"),
            descending.map { it.name }
        )
    }

    @Test
    fun sortsByPermissionAndOwnerWithNameTieBreak() {
        val entries = listOf(
            FileEntry("b.txt", false, permission = "-rw-r--r--", owner = "www-data"),
            FileEntry("a.txt", false, permission = "-rwxr-xr-x", owner = "root"),
            FileEntry("c.txt", false, permission = "-rw-r--r--", owner = "root")
        )
        val byOwner = sortEntries(entries, SortOrder(SortField.OWNER, true))
        assertEquals(listOf("a.txt", "c.txt", "b.txt"), byOwner.map { it.name })
        val byPermission = sortEntries(entries, SortOrder(SortField.PERMISSION, false))
        assertEquals(listOf("a.txt", "b.txt", "c.txt"), byPermission.map { it.name })
    }

    @Test
    fun computesTransferPercentage() {
        val base = TransferJob(
            id = 1,
            kind = TransferKind.UPLOAD_FILE,
            displayName = "big.bin",
            remotePath = "/big.bin",
            localFs = null,
            localName = "big.bin",
            site = SiteProfile(),
            totalBytes = 1000,
            bytesDone = 425,
            status = TransferStatus.RUNNING
        )
        assertEquals(42, base.percent ?: -1)
        assertEquals(0.425f, base.progress ?: -1f, 0.0001f)
        assertEquals(0, base.copy(bytesDone = 0).percent ?: -1)
        assertEquals(100, base.copy(bytesDone = 1000).percent ?: -1)
        assertEquals(100, base.copy(bytesDone = 2000).percent ?: -1)
        assertNull(base.copy(totalBytes = 0).percent)
        assertNull(base.copy(totalBytes = 0).progress)
    }

    @Test
    fun summarizesTransferBatchFileCounts() {
        fun job(
            id: Int,
            kind: TransferKind,
            batchId: Int,
            status: TransferStatus,
            totalFiles: Int = 0,
            filesDone: Int = 0,
            known: Boolean = false
        ) = TransferJob(
            id = id,
            kind = kind,
            displayName = "job$id",
            remotePath = "/job$id",
            localFs = null,
            localName = "job$id",
            site = SiteProfile(),
            status = status,
            totalFiles = totalFiles,
            filesDone = filesDone,
            fileCountKnown = known,
            batchId = batchId
        )

        val oldDone = job(1, TransferKind.UPLOAD_FILE, 1, TransferStatus.COMPLETED, 1, 1, true)
        val runningFolder = job(2, TransferKind.UPLOAD_DIRECTORY, 2, TransferStatus.RUNNING, 20, 5, true)
        val pendingFolder = job(3, TransferKind.UPLOAD_DIRECTORY, 2, TransferStatus.QUEUED)
        val unknown = transferBatchProgress(listOf(oldDone, runningFolder, pendingFolder))!!
        assertEquals(2, unknown.batchId)
        assertEquals(20, unknown.totalFiles)
        assertEquals(5, unknown.filesDone)
        assertFalse(unknown.filesKnown)
        assertNull(unknown.remainingFiles)
        assertEquals(0.25f, runningFolder.fileProgress ?: -1f, 0.0001f)
        assertEquals(15, runningFolder.remainingFiles ?: -1)

        val known = transferBatchProgress(
            listOf(
                oldDone,
                runningFolder,
                pendingFolder.copy(
                    status = TransferStatus.COMPLETED,
                    totalFiles = 7,
                    filesDone = 7,
                    fileCountKnown = true
                )
            )
        )!!
        assertEquals(27, known.totalFiles)
        assertEquals(12, known.filesDone)
        assertTrue(known.filesKnown)
        assertEquals(15, known.remainingFiles ?: -1)
        assertEquals(12f / 27f, known.fileProgress ?: -1f, 0.0001f)
        assertNull(transferBatchProgress(emptyList()))
    }

    @Test
    fun parsesStoredColumnWidthsAndRejectsInvalidValues() {
        val widths = ColumnWidths(
            name = 140f,
            extension = 68f,
            permission = 74f,
            owner = 50f,
            size = 50f,
            modified = 70f
        )
        assertEquals(widths, parseColumnWidths(widths.toStorageString()))
        assertNull(parseColumnWidths(null))
        assertNull(parseColumnWidths(""))
        assertNull(parseColumnWidths("1,2,3"))
        assertNull(parseColumnWidths("1,2,3,4,5,0"))
        assertNull(parseColumnWidths("1,2,3,4,5,NaN"))
        assertNull(parseColumnWidths("1,2,3,4,5,Infinity"))
    }
}
