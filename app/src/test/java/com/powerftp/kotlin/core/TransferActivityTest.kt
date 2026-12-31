package com.powerftp.kotlin.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferActivityTest {
    private val site = SiteProfile(
        id = "site",
        name = "Site",
        protocol = "FTPS",
        host = "127.0.0.1",
        port = 2121,
        username = "user",
        password = "secret",
        remotePath = "/",
        localPath = "",
        passiveMode = true,
        trustInvalidCertificate = true
    )
    private val localDir = Files.createTempDirectory("powerftp-activity").toFile()
    private val localFolder = FileLocalFs(localDir, localDir)

    private fun job(
        kind: TransferKind,
        remotePath: String,
        localName: String = "file.bin",
        currentItem: String = "",
        status: TransferStatus = TransferStatus.RUNNING
    ) = TransferJob(
        id = 1,
        kind = kind,
        displayName = localName,
        remotePath = remotePath,
        localFs = localFolder,
        localName = localName,
        site = site,
        currentItem = currentItem,
        status = status
    )

    @Test fun uploadFileMarksOnlyTheTargetFile() {
        val entries = listOf(FileEntry("target.bin", false), FileEntry("other.bin", false))
        val names = activeTransferRowNames(
            entries,
            "/upload/",
            local = false,
            jobs = listOf(job(TransferKind.UPLOAD_FILE, "/upload/target.bin", localName = "target.bin"))
        )
        assertEquals(setOf("target.bin"), names)
    }

    @Test fun uploadFolderMarksFolderRowAndCurrentChildAndAncestors() {
        val folderJobs = listOf(
            job(TransferKind.UPLOAD_DIRECTORY, "/dest/Folder/", localName = "Folder", currentItem = "sub/current.bin")
        )
        val parentRows = listOf(FileEntry("Folder", true), FileEntry("Other", true))
        assertEquals(
            setOf("Folder"),
            activeTransferRowNames(parentRows, "/dest/", local = false, jobs = folderJobs)
        )

        val insideRows = listOf(
            FileEntry("sub", true),
            FileEntry("finished.bin", false)
        )
        assertEquals(
            setOf("sub"),
            activeTransferRowNames(insideRows, "/dest/Folder/", local = false, jobs = folderJobs)
        )
        assertEquals(
            setOf("current.bin"),
            activeTransferRowNames(
                listOf(FileEntry("current.bin", false), FileEntry("finished.bin", false)),
                "/dest/Folder/sub/",
                local = false,
                jobs = folderJobs
            )
        )
    }

    @Test fun downloadFileMarksLocalTargetAndTemporaryDownload() {
        val jobs = listOf(job(TransferKind.DOWNLOAD_FILE, "/remote/file.bin", localName = "file.bin"))
        val entries = listOf(
            FileEntry("file.bin", false),
            FileEntry(".powerftp-abc.part", false, isHidden = true),
            FileEntry("file.bin.pftmp", false, isHidden = true),
            FileEntry("other.bin", false)
        )
        val names = activeTransferRowNames(
            entries,
            localFolder.displayPath,
            local = true,
            jobs = jobs
        )
        assertEquals(setOf("file.bin", ".powerftp-abc.part", "file.bin.pftmp"), names)
    }

    @Test fun downloadFolderMarksFolderAndNestedCurrentItem() {
        localFolder.createDirectory("Folder")
        val jobs = listOf(
            job(
                TransferKind.DOWNLOAD_DIRECTORY,
                "/remote/Folder/",
                localName = "Folder",
                currentItem = "sub/file.bin"
            )
        )
        val rows = listOf(FileEntry("Folder", true), FileEntry("Other", true))
        assertEquals(
            setOf("Folder"),
            activeTransferRowNames(rows, localFolder.displayPath, local = true, jobs = jobs)
        )
        val root = localFolder.childDirectory("Folder") as FileLocalFs
        root.createDirectory("sub")
        val innerRows = listOf(FileEntry("sub", true), FileEntry("finished.bin", false))
        assertEquals(
            setOf("sub"),
            activeTransferRowNames(innerRows, root.displayPath, local = true, jobs = jobs)
        )
        assertEquals(
            setOf("file.bin"),
            activeTransferRowNames(
                listOf(FileEntry("file.bin", false), FileEntry("finished.bin", false)),
                root.childDirectory("sub").displayPath,
                local = true,
                jobs = jobs
            )
        )
    }

    @Test fun onlyRunningJobsAnimateAndPanesDoNotCrossMatch() {
        val jobs = listOf(
            job(TransferKind.UPLOAD_FILE, "/upload/target.bin", status = TransferStatus.QUEUED)
        )
        assertEquals(
            emptySet<String>(),
            activeTransferRowNames(listOf(FileEntry("target.bin", false)), "/upload/", local = false, jobs = jobs)
        )
        val runningUpload = listOf(job(TransferKind.UPLOAD_FILE, "/upload/target.bin", localName = "target.bin"))
        assertEquals(
            emptySet<String>(),
            activeTransferRowNames(listOf(FileEntry("target.bin", false)), localFolder.displayPath, local = true, jobs = runningUpload)
        )
    }

    @Test fun queuedAndRunningJobsAreTheOnlyActiveOnes() {
        for (status in TransferStatus.values()) {
            val active = status == TransferStatus.QUEUED || status == TransferStatus.RUNNING
            assertEquals(
                "unexpected active state for $status",
                active,
                job(TransferKind.UPLOAD_FILE, "/upload/target.bin", status = status).isActive
            )
        }
    }
}
