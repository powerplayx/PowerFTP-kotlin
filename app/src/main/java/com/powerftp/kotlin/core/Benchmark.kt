package com.powerftp.kotlin.core

import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Locale

/** Steps shown in the benchmark screen and stored in every report, in run order. */
val BENCHMARK_STEP_NAMES = listOf(
    "Create local folder",
    "Download shop",
    "Upload folder",
    "Delete local folder",
    "Set remote permissions",
    "Delete remote folder"
)

/**
 * Fixed inputs for the PowerFTP Kotlin vs File Manager+ benchmark. The password is
 * kept in memory for the run but is never written to the exported report.
 */
data class BenchmarkConfig(
    val host: String = "192.168.1.104",
    val port: Int = 21,
    val username: String = "deck",
    val password: String = "0000",
    val remoteSourceDirectory: String = "/Documents/www/shop",
    val localRoot: String = "/storage/emulated/0",
    val appName: String = "PowerFTP kolin",
    val remoteUploadsParent: String = "/Downloads",
    val remoteBenchmarkFolder: String = "up-benchmark",
    val permissionMode: String = "0755",
    val recursivePermissions: Boolean = false,
    val resultDirectory: String = "/storage/emulated/0/Documents/PowerFTPBenchmark"
) {
    val localFolder: File get() = File(localRoot, appName)
    val localFolderPath: String get() = localFolder.path
    val remoteParentPath: String get() = FtpPaths.normalizeRemoteDirectory(remoteUploadsParent)
    val remoteUpPath: String
        get() = FtpPaths.combineRemoteDirectory(remoteParentPath, remoteBenchmarkFolder)
    val remoteUploadPath: String
        get() = FtpPaths.combineRemoteDirectory(remoteUpPath, appName)

    fun redactedCopy(): BenchmarkConfig = copy(password = "")
}

data class BenchmarkEnvironment(
    val appVersion: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val manufacturer: String = "",
    val deviceModel: String = ""
)

data class BenchmarkStep(
    val number: Int,
    val name: String,
    val status: String = STATUS_PENDING,
    val startedAt: String = "",
    val finishedAt: String = "",
    val durationMs: Long = 0,
    val bytes: Long = 0,
    val files: Int = 0,
    val directories: Int = 0,
    val detail: String = ""
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_OK = "OK"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_SKIPPED = "SKIPPED"
    }
}

data class BenchmarkTotals(
    val totalMs: Long,
    val successfulSteps: Int,
    val failedSteps: Int,
    val skippedSteps: Int,
    val files: Int,
    val directories: Int,
    val downloadBytes: Long,
    val downloadMs: Long,
    val downloadMiBPerSec: Double,
    val uploadBytes: Long,
    val uploadMs: Long,
    val uploadMiBPerSec: Double
)

data class BenchmarkReport(
    val environment: BenchmarkEnvironment,
    val config: BenchmarkConfig,
    val startedAt: String,
    val finishedAt: String,
    val success: Boolean,
    val error: String,
    val steps: List<BenchmarkStep>,
    val totals: BenchmarkTotals
)

sealed interface BenchmarkEvent {
    data class StepStarted(val number: Int, val name: String) : BenchmarkEvent
    data class Progress(
        val number: Int,
        val filesDone: Int,
        val bytesDone: Long,
        val message: String
    ) : BenchmarkEvent

    data class StepFinished(val step: BenchmarkStep) : BenchmarkEvent
    data class Completed(val report: BenchmarkReport) : BenchmarkEvent
}

private data class StepDetails(
    val bytes: Long = 0,
    val files: Int = 0,
    val directories: Int = 0,
    val detail: String = ""
)

private data class TreeStats(val files: Int, val directories: Int, val bytes: Long)

private class BenchmarkAbort(message: String) : Exception(message)

/**
 * Runs the six-step benchmark against one FTP server.
 *
 * Preconditions are prepared outside the timed steps: the client is already logged in,
 * stale local/remote benchmark folders are removed, an empty `/Downloads/up-benchmark`
 * folder is created, and `/Documents/www/shop` is left untouched. Each timed step then
 * starts on its own and is recorded with a monotonic clock.
 */
fun runBenchmark(
    config: BenchmarkConfig,
    environment: BenchmarkEnvironment = BenchmarkEnvironment(),
    onEvent: (BenchmarkEvent) -> Unit = {}
): BenchmarkReport {
    val startedAt = nowIso()
    val steps = ArrayList<BenchmarkStep>()
    val mode = normalizeUnixMode(config.permissionMode)
    val localRoot = File(config.localRoot)
    val parentFs: FileLocalFs
    val client = FtpClient(
        SiteProfile(
            name = "PowerFTP benchmark",
            host = config.host,
            port = config.port,
            protocol = "ftp",
            username = config.username,
            password = config.password,
            remotePath = config.remoteUploadsParent,
            passiveMode = true
        )
    )
    var clientOpened = false
    var failure = ""

    fun executeStep(
        number: Int,
        name: String,
        block: (progress: (Int, Long, String) -> Unit) -> StepDetails
    ): BenchmarkStep {
        onEvent(BenchmarkEvent.StepStarted(number, name))
        val stepStartNs = System.nanoTime()
        val stepStartedAt = nowIso()
        val progress: (Int, Long, String) -> Unit = { filesDone, bytesDone, message ->
            onEvent(BenchmarkEvent.Progress(number, filesDone, bytesDone, message))
        }
        val step = try {
            val details = block(progress)
            BenchmarkStep(
                number = number,
                name = name,
                status = BenchmarkStep.STATUS_OK,
                startedAt = stepStartedAt,
                finishedAt = nowIso(),
                durationMs = elapsedMs(stepStartNs),
                bytes = details.bytes,
                files = details.files,
                directories = details.directories,
                detail = details.detail
            )
        } catch (e: Exception) {
            BenchmarkStep(
                number = number,
                name = name,
                status = BenchmarkStep.STATUS_FAILED,
                startedAt = stepStartedAt,
                finishedAt = nowIso(),
                durationMs = elapsedMs(stepStartNs),
                detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            )
        }
        steps.add(step)
        onEvent(BenchmarkEvent.StepFinished(step))
        return step
    }

    fun requireOk(step: BenchmarkStep) {
        if (step.status != BenchmarkStep.STATUS_OK) {
            throw BenchmarkAbort("Step ${step.number} (${step.name}) failed: ${step.detail}")
        }
    }

    try {
        if (mode == null) throw IOException("The permission mode must contain three or four octal digits.")
        if (!localRoot.isDirectory) throw IOException("Local storage is not available: ${config.localRoot}")
        if (!FtpPaths.isValidRemoteName(config.appName)) throw IOException("Enter a valid local folder name.")
        if (!FtpPaths.isValidRemoteName(config.remoteBenchmarkFolder)) {
            throw IOException("Enter a valid remote benchmark folder name.")
        }
        if (!FtpPaths.isValidRemoteName(config.remoteUploadsParent.trim('/').substringAfterLast('/'))) {
            throw IOException("Enter a valid remote upload parent folder.")
        }
        parentFs = FileLocalFs(localRoot, localRoot)
        val appDirectory = config.localFolder
        val appFs: LocalFs
        var appStats = TreeStats(0, 0, 0)

        // Untimed preconditions: clear leftovers and create the destination preconditions.
        if (appDirectory.exists()) parentFs.deleteEntry(config.appName, recursive = true)
        client.open()
        clientOpened = true
        val parentPath = config.remoteParentPath
        val leftover = client.list(parentPath, includeHidden = true)
            .any { it.name == config.remoteBenchmarkFolder }
        if (leftover) {
            val failures = client.deleteRemoteDirectoryRecursive(config.remoteUpPath)
            if (failures.isNotEmpty()) {
                throw IOException("Could not remove the previous remote benchmark folder: ${failures.first()}")
            }
        }
        client.ensureDirectory(config.remoteUpPath)

        // 1. Create the local {app-name} folder.
        val step1 = executeStep(1, BENCHMARK_STEP_NAMES[0]) {
            parentFs.createDirectory(config.appName)
            StepDetails(detail = "Created ${appDirectory.path}")
        }
        requireOk(step1)
        appFs = parentFs.childDirectory(config.appName)

        // 2. Download /Documents/www/shop into {app-name}/shop.
        val step2 = executeStep(2, BENCHMARK_STEP_NAMES[1]) { progress ->
            appFs.createDirectory("shop")
            val shopFs = appFs.childDirectory("shop")
            var bytes = 0L
            var files = 0
            var current = "shop"
            var lastReported = 0L
            client.downloadDirectory(
                remoteDirectory = config.remoteSourceDirectory,
                targetDirectory = shopFs,
                progress = { count ->
                    bytes += count
                    if (bytes - lastReported >= 512 * 1024) {
                        lastReported = bytes
                        progress(files, bytes, "Downloading $current")
                    }
                },
                currentItem = { name ->
                    files++
                    current = name
                }
            )
            val stats = treeStats(File(appDirectory, "shop"))
            val details = StepDetails(
                bytes = stats.bytes,
                files = stats.files,
                directories = stats.directories,
                detail = "Downloaded ${stats.files} files (${stats.directories} folders) into shop/"
            )
            progress(stats.files, stats.bytes, "Download complete")
            // Keep the compiler's definite-assignment check happy and record the local tree for step 3.
            appStats = treeStats(appDirectory)
            details
        }
        requireOk(step2)

        // 3. Upload {app-name} into the existing premade /Downloads/up-benchmark folder.
        val uploadDetails = StepDetails(
            bytes = appStats.bytes,
            files = appStats.files,
            directories = appStats.directories,
            detail = "Uploaded local folder into ${config.remoteUploadPath}"
        )
        val step3 = executeStep(3, BENCHMARK_STEP_NAMES[2]) { progress ->
            var bytes = 0L
            var files = 0
            var current = config.appName
            var lastReported = 0L
            client.uploadDirectory(
                sourceDirectory = appFs,
                remoteDirectory = config.remoteUploadPath,
                progress = { count ->
                    bytes += count
                    if (bytes - lastReported >= 512 * 1024) {
                        lastReported = bytes
                        progress(files, bytes, "Uploading $current")
                    }
                },
                currentItem = { name ->
                    files++
                    current = name
                }
            )
            progress(appStats.files, appStats.bytes, "Upload complete")
            uploadDetails
        }
        requireOk(step3)

        // 4. Delete the local {app-name} folder.
        val step4 = executeStep(4, BENCHMARK_STEP_NAMES[3]) {
            parentFs.deleteEntry(config.appName, recursive = true)
            if (appDirectory.exists()) throw IOException("The local folder is still present after deletion.")
            StepDetails(detail = "Deleted ${appDirectory.path}")
        }
        requireOk(step4)

        // 5. Set remote permissions on /Downloads/up-benchmark.
        val step5 = executeStep(5, BENCHMARK_STEP_NAMES[4]) {
            if (config.recursivePermissions) {
                val failures = client.setPermissionsRecursive(config.remoteUpPath, mode)
                if (failures.isNotEmpty()) {
                    throw IOException("Could not set permissions on every item: ${failures.first()}")
                }
            } else {
                client.setPermission(config.remoteUpPath, mode)
            }
            StepDetails(
                files = 1,
                detail = "SITE CHMOD $mode on ${config.remoteUpPath}" +
                    if (config.recursivePermissions) " (recursive)" else " (folder only)"
            )
        }
        requireOk(step5)

        // 6. Delete /Downloads/up-benchmark and the upload inside it.
        val step6 = executeStep(6, BENCHMARK_STEP_NAMES[5]) {
            val failures = client.deleteRemoteDirectoryRecursive(config.remoteUpPath)
            if (failures.isNotEmpty()) {
                throw IOException("Could not delete every remote item: ${failures.first()}")
            }
            val stillThere = client.list(parentPath, includeHidden = true)
                .any { it.name == config.remoteBenchmarkFolder }
            if (stillThere) throw IOException("The remote benchmark folder is still present after deletion.")
            StepDetails(detail = "Deleted ${config.remoteUpPath}")
        }
        requireOk(step6)
    } catch (e: Exception) {
        failure = if (e is BenchmarkAbort) {
            e.message ?: "A benchmark step failed."
        } else {
            e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        }
    } finally {
        if (clientOpened) runCatching { client.close() }
    }

    for ((index, name) in BENCHMARK_STEP_NAMES.withIndex()) {
        val number = index + 1
        if (steps.none { it.number == number }) {
            val status = if (failure.isBlank()) BenchmarkStep.STATUS_PENDING else BenchmarkStep.STATUS_SKIPPED
            steps.add(
                BenchmarkStep(
                    number = number,
                    name = name,
                    status = status,
                    detail = if (failure.isBlank()) "Not run." else "Skipped after an earlier failure."
                )
            )
        }
    }
    steps.sortBy { it.number }

    val downloadStep = steps.firstOrNull { it.number == 2 && it.status == BenchmarkStep.STATUS_OK }
    val uploadStep = steps.firstOrNull { it.number == 3 && it.status == BenchmarkStep.STATUS_OK }
    val downloadMs = downloadStep?.durationMs ?: 0
    val uploadMs = uploadStep?.durationMs ?: 0
    val downloadBytes = downloadStep?.bytes ?: 0
    val uploadBytes = uploadStep?.bytes ?: 0
    val success = failure.isBlank() && steps.all { it.status == BenchmarkStep.STATUS_OK }
    if (!success && failure.isBlank()) {
        failure = "Not every benchmark step completed."
    }
    val totals = BenchmarkTotals(
        totalMs = steps.sumOf { it.durationMs },
        successfulSteps = steps.count { it.status == BenchmarkStep.STATUS_OK },
        failedSteps = steps.count { it.status == BenchmarkStep.STATUS_FAILED },
        skippedSteps = steps.count { it.status == BenchmarkStep.STATUS_SKIPPED || it.status == BenchmarkStep.STATUS_PENDING },
        files = downloadStep?.files ?: 0,
        directories = downloadStep?.directories ?: 0,
        downloadBytes = downloadBytes,
        downloadMs = downloadMs,
        downloadMiBPerSec = mebibytesPerSecond(downloadBytes, downloadMs),
        uploadBytes = uploadBytes,
        uploadMs = uploadMs,
        uploadMiBPerSec = mebibytesPerSecond(uploadBytes, uploadMs)
    )
    val report = BenchmarkReport(
        environment = environment,
        config = config.redactedCopy(),
        startedAt = startedAt,
        finishedAt = nowIso(),
        success = success,
        error = failure,
        steps = steps.toList(),
        totals = totals
    )
    onEvent(BenchmarkEvent.Completed(report))
    return report
}

private fun treeStats(directory: File): TreeStats {
    var files = 0
    var directories = 0
    var bytes = 0L
    fun visit(current: File) {
        val children = current.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                directories++
                visit(child)
            } else {
                files++
                bytes += child.length()
            }
        }
    }
    visit(directory)
    return TreeStats(files, directories, bytes)
}

private fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000L

private fun nowIso(): String = Instant.now().toString()

private fun mebibytesPerSecond(bytes: Long, durationMs: Long): Double {
    if (bytes <= 0 || durationMs <= 0) return 0.0
    return bytes / 1_048_576.0 / (durationMs / 1000.0)
}

/** A pretty JSON document suitable for archival with the benchmark report. */
fun BenchmarkReport.toJson(): String {
    val document = linkedMapOf<String, Any?>(
        "schema" to "powerftp-kotlin-benchmark-v1",
        "benchmark" to "PowerFTP kolin vs File manager +",
        "success" to success,
        "error" to error,
        "startedAt" to startedAt,
        "finishedAt" to finishedAt,
        "environment" to linkedMapOf(
            "app" to "PowerFTP Kotlin",
            "appVersion" to environment.appVersion,
            "androidVersion" to environment.androidVersion,
            "sdkInt" to environment.sdkInt,
            "manufacturer" to environment.manufacturer,
            "deviceModel" to environment.deviceModel
        ),
        "config" to linkedMapOf(
            "protocol" to "ftp",
            "host" to config.host,
            "port" to config.port,
            "username" to config.username,
            "password" to "[not recorded]",
            "remoteSourceDirectory" to config.remoteSourceDirectory,
            "localRoot" to config.localRoot,
            "appName" to config.appName,
            "localFolder" to config.localFolderPath,
            "remoteUploadsParent" to config.remoteParentPath,
            "remoteBenchmarkFolder" to config.remoteBenchmarkFolder,
            "remoteUpPath" to config.remoteUpPath,
            "remoteUploadPath" to config.remoteUploadPath,
            "permissionMode" to normalizeUnixMode(config.permissionMode),
            "recursivePermissions" to config.recursivePermissions,
            "resultDirectory" to config.resultDirectory
        ),
        "steps" to steps.map { step ->
            linkedMapOf(
                "number" to step.number,
                "name" to step.name,
                "status" to step.status,
                "startedAt" to step.startedAt,
                "finishedAt" to step.finishedAt,
                "durationMs" to step.durationMs,
                "bytes" to step.bytes,
                "files" to step.files,
                "directories" to step.directories,
                "detail" to step.detail
            )
        },
        "summary" to linkedMapOf(
            "totalMs" to totals.totalMs,
            "successfulSteps" to totals.successfulSteps,
            "failedSteps" to totals.failedSteps,
            "skippedSteps" to totals.skippedSteps,
            "files" to totals.files,
            "directories" to totals.directories,
            "downloadBytes" to totals.downloadBytes,
            "downloadMs" to totals.downloadMs,
            "downloadMiBPerSec" to totals.downloadMiBPerSec,
            "uploadBytes" to totals.uploadBytes,
            "uploadMs" to totals.uploadMs,
            "uploadMiBPerSec" to totals.uploadMiBPerSec
        )
    )
    return Json.stringify(document, pretty = true)
}

/** Writes the report JSON to the configured result folder and returns the file. */
fun saveBenchmarkReport(report: BenchmarkReport, directory: File): File {
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("Could not create the benchmark result folder: ${directory.path}")
    }
    val file = File(directory, "powerftp-kotlin-benchmark.json")
    file.writeText(report.toJson(), Charsets.UTF_8)
    return file
}

/** Formats a duration for the UI: "0.42 s", "12.3 s", "3m 07s". */
fun formatBenchmarkDuration(durationMs: Long): String {
    if (durationMs < 0) return "—"
    if (durationMs < 1000) return String.format(Locale.US, "%.0f ms", durationMs.toDouble())
    val seconds = durationMs / 1000.0
    if (seconds < 60) return String.format(Locale.US, "%.2f s", seconds)
    val minutes = (durationMs / 60000)
    val remainder = (durationMs % 60000) / 1000
    return String.format(Locale.US, "%dm %02ds", minutes, remainder)
}
