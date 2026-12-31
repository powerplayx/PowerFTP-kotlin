package com.powerftp.kotlin.core

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class TransferKind { UPLOAD_FILE, DOWNLOAD_FILE, UPLOAD_DIRECTORY, DOWNLOAD_DIRECTORY }

enum class TransferStatus { QUEUED, RUNNING, COMPLETED, FAILED, CANCELED }

private const val MAX_PARALLEL_JOBS = 2
private const val PROGRESS_PUBLISH_INTERVAL_NS = 150_000_000L

private val TransferKind.isDirectoryKind: Boolean
    get() = this == TransferKind.UPLOAD_DIRECTORY || this == TransferKind.DOWNLOAD_DIRECTORY

private fun sameConnectionSettings(a: SiteProfile, b: SiteProfile): Boolean =
    a.host.equals(b.host, ignoreCase = true) &&
        a.port == b.port &&
        a.useTls == b.useTls &&
        a.username == b.username &&
        a.password == b.password &&
        a.passiveMode == b.passiveMode &&
        a.trustInvalidCertificate == b.trustInvalidCertificate

data class TransferJob(
    val id: Int,
    val kind: TransferKind,
    val displayName: String,
    val remotePath: String,
    val localFs: LocalFs?,
    val localName: String,
    val site: SiteProfile,
    val totalBytes: Long = 0,
    val bytesDone: Long = 0,
    val status: TransferStatus = TransferStatus.QUEUED,
    val error: String = "",
    val currentItem: String = "",
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
    val totalFiles: Int = 0,
    val filesDone: Int = 0,
    val fileCountKnown: Boolean = false,
    val batchId: Int = 0
) {
    val isUpload: Boolean get() = kind == TransferKind.UPLOAD_FILE || kind == TransferKind.UPLOAD_DIRECTORY
    val isDirectory: Boolean get() = kind == TransferKind.UPLOAD_DIRECTORY || kind == TransferKind.DOWNLOAD_DIRECTORY
    val isActive: Boolean get() = status == TransferStatus.QUEUED || status == TransferStatus.RUNNING
    val progress: Float?
        get() = if (totalBytes > 0) (bytesDone.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else null
    /** Whole-percent progress for display, or null when the total size is unknown. */
    val percent: Int?
        get() = progress?.let { (it * 100f).toInt().coerceIn(0, 100) }
    /** File-level progress for folder transfers, or null while the file count is unknown. */
    val fileProgress: Float?
        get() = when {
            !fileCountKnown -> null
            totalFiles <= 0 -> 1f
            else -> (filesDone.toDouble() / totalFiles.toDouble()).toFloat().coerceIn(0f, 1f)
        }
    /** Files still to transfer in this job, or null while the file count is unknown. */
    val remainingFiles: Int?
        get() = if (fileCountKnown) (totalFiles - filesDone).coerceAtLeast(0) else null
}

data class TransferBatchProgress(
    val batchId: Int,
    val totalFiles: Int,
    val filesDone: Int,
    val filesKnown: Boolean
) {
    val remainingFiles: Int?
        get() = if (filesKnown) (totalFiles - filesDone).coerceAtLeast(0) else null
    val fileProgress: Float?
        get() = when {
            !filesKnown -> null
            totalFiles <= 0 -> 1f
            else -> (filesDone.toDouble() / totalFiles.toDouble()).toFloat().coerceIn(0f, 1f)
        }
}

/**
 * File-level progress for the newest batch in [jobs]. Queued or running folder jobs
 * whose files have not been enumerated yet make [TransferBatchProgress.filesKnown] false.
 */
fun transferBatchProgress(jobs: List<TransferJob>): TransferBatchProgress? {
    if (jobs.isEmpty()) return null
    val batchId = jobs.maxOf { it.batchId }
    val batch = jobs.filter { it.batchId == batchId }
    val unknownActive = batch.any { it.isActive && !it.fileCountKnown }
    return TransferBatchProgress(
        batchId = batchId,
        totalFiles = batch.sumOf { it.totalFiles },
        filesDone = batch.sumOf { it.filesDone },
        filesKnown = !unknownActive
    )
}

/**
 * A FIFO transfer queue with up to two background workers. A worker reuses its FTP/FTPS
 * control connection across consecutive jobs for the same site, so batches of small files
 * do not pay a login for every file; a job for a different site replaces that connection.
 * Directory jobs can still use a second connection to copy two files at once, and a shared
 * gate keeps the total number of active file copies at two. Progress is exposed as
 * immutable snapshots through [jobs]. Canceling the active job closes its sockets
 * immediately.
 */
class TransferQueue(
    private val clientFactory: (SiteProfile) -> FtpClient = { FtpClient(it) }
) : Closeable {
    private class JobState(
        val id: Int,
        val kind: TransferKind,
        val displayName: String,
        val remotePath: String,
        val localFs: LocalFs?,
        val localName: String,
        val site: SiteProfile,
        val totalBytes: Long,
        var batchId: Int
    ) {
        @Volatile var status: TransferStatus = TransferStatus.QUEUED
        @Volatile var bytesDone: Long = 0
        @Volatile var error: String = ""
        @Volatile var currentItem: String = ""
        @Volatile var startedAt: Long = 0
        @Volatile var finishedAt: Long = 0
        @Volatile var cancelRequested: Boolean = false
        @Volatile var client: FtpClient? = null
        @Volatile var totalFiles: Int = 0
        @Volatile var filesDone: Int = 0
        @Volatile var fileCountKnown: Boolean = false
        val clients = ArrayList<FtpClient>()

        fun snapshot(): TransferJob = TransferJob(
            id = id,
            kind = kind,
            displayName = displayName,
            remotePath = remotePath,
            localFs = localFs,
            localName = localName,
            site = site,
            totalBytes = totalBytes,
            bytesDone = bytesDone,
            status = status,
            error = error,
            currentItem = currentItem,
            startedAt = startedAt,
            finishedAt = finishedAt,
            totalFiles = totalFiles,
            filesDone = filesDone,
            fileCountKnown = fileCountKnown,
            batchId = batchId
        )
    }

    /**
     * Worker-owned connection reused across consecutive jobs for the same site settings.
     * Only the worker thread uses it; active sockets are also registered on [JobState] so
     * cancellation can still close them from another thread.
     */
    private inner class WorkerSession {
        private var client: FtpClient? = null
        private var site: SiteProfile? = null

        fun takeFor(requested: SiteProfile): FtpClient? {
            val current = client
            val currentSite = site
            if (current != null && current.isConnected && currentSite != null &&
                sameConnectionSettings(currentSite, requested)
            ) return current
            close()
            return null
        }

        fun replace(requested: SiteProfile): FtpClient {
            close()
            val created = clientFactory(requested)
            site = requested
            client = created
            return created
        }

        fun close() {
            val current = client
            client = null
            site = null
            if (current != null) {
                try { current.close() } catch (_: Exception) {}
            }
        }
    }

    private val lock = Any()
    private val states = ArrayList<JobState>()
    private val pending = ArrayDeque<JobState>()
    private var nextId = 1
    private var currentBatchId = 0
    private var workerCount = 0
    private var lastProgressPublish = 0L
    private val executor = Executors.newFixedThreadPool(MAX_PARALLEL_JOBS) { runnable ->
        Thread(runnable, "PowerFTP transfer queue").apply { isDaemon = true }
    }

    private val _jobs = MutableStateFlow<List<TransferJob>>(emptyList())
    val jobs: StateFlow<List<TransferJob>> = _jobs

    /** Called (on the queue worker thread) after a job finishes. */
    @Volatile var onJobFinished: (() -> Unit)? = null

    /** Called (on the queue worker thread) when the queue becomes empty. */
    @Volatile var onIdle: (() -> Unit)? = null

    val isBusy: Boolean
        get() = synchronized(lock) { pending.isNotEmpty() || states.any { it.status == TransferStatus.RUNNING } }

    fun enqueueUploadFile(
        sourceDirectory: LocalFs,
        fileName: String,
        remoteDirectory: String,
        totalBytes: Long,
        site: SiteProfile
    ): TransferJob = enqueue(
        TransferKind.UPLOAD_FILE,
        fileName,
        FtpPaths.combineRemotePath(remoteDirectory, fileName),
        sourceDirectory,
        fileName,
        totalBytes,
        site
    )

    fun enqueueUploadDirectory(
        sourceDirectory: LocalFs,
        folderName: String,
        remoteDirectory: String,
        site: SiteProfile
    ): TransferJob = enqueue(
        TransferKind.UPLOAD_DIRECTORY,
        "$folderName/",
        FtpPaths.combineRemoteDirectory(remoteDirectory, folderName),
        sourceDirectory,
        folderName,
        0,
        site
    )

    fun enqueueDownloadFile(
        remoteDirectory: String,
        remoteName: String,
        targetDirectory: LocalFs,
        totalBytes: Long,
        site: SiteProfile
    ): TransferJob {
        val localName = FtpPaths.sanitizeLocalFileName(remoteName)
        return enqueue(
            TransferKind.DOWNLOAD_FILE,
            remoteName,
            FtpPaths.combineRemotePath(remoteDirectory, remoteName),
            targetDirectory,
            localName,
            totalBytes,
            site
        )
    }

    fun enqueueDownloadDirectory(
        remoteDirectory: String,
        remoteName: String,
        targetParentDirectory: LocalFs,
        site: SiteProfile
    ): TransferJob = enqueue(
        TransferKind.DOWNLOAD_DIRECTORY,
        "$remoteName/",
        FtpPaths.combineRemoteDirectory(remoteDirectory, remoteName),
        targetParentDirectory,
        FtpPaths.sanitizeLocalFileName(remoteName),
        0,
        site
    )

    private fun enqueue(
        kind: TransferKind,
        displayName: String,
        remotePath: String,
        localFs: LocalFs,
        localName: String,
        totalBytes: Long,
        site: SiteProfile
    ): TransferJob {
        val siteCopy = site.cloneSite()
        synchronized(lock) {
            val batchId = if (hasActiveJobsLocked()) {
                if (currentBatchId == 0) currentBatchId = 1
                currentBatchId
            } else {
                currentBatchId += 1
                currentBatchId
            }
            val job = JobState(
                nextId++,
                kind,
                displayName,
                remotePath,
                localFs,
                localName,
                siteCopy,
                totalBytes.coerceAtLeast(0),
                batchId
            )
            job.fileCountKnown = !kind.isDirectoryKind
            job.totalFiles = if (kind.isDirectoryKind) 0 else 1
            states.add(job)
            pending.addLast(job)
            ensureWorkersLocked()
            publishLocked()
            return job.snapshot()
        }
    }

    private fun hasActiveJobsLocked(): Boolean =
        pending.isNotEmpty() || states.any { it.status == TransferStatus.RUNNING }

    /** Stops the active job. Pending jobs remain queued and run afterwards. */
    fun cancelCurrent(): Boolean {
        var clients: List<FtpClient> = emptyList()
        synchronized(lock) {
            val active = states.firstOrNull { it.status == TransferStatus.RUNNING } ?: return false
            active.cancelRequested = true
            clients = active.clients.toList().ifEmpty { listOfNotNull(active.client) }
        }
        for (client in clients) {
            try { client.cancel() } catch (_: Exception) {}
        }
        return true
    }

    /**
     * Cancels queued jobs and aborts the active one. Used when disconnecting a site.
     * Completed and failed history is retained.
     */
    fun cancelAll() {
        val clients = ArrayList<FtpClient>()
        synchronized(lock) {
            val now = System.currentTimeMillis()
            while (pending.isNotEmpty()) {
                val queued = pending.removeFirst()
                queued.cancelRequested = true
                queued.status = TransferStatus.CANCELED
                queued.finishedAt = now
                queued.currentItem = ""
            }
            for (state in states) {
                if (state.status == TransferStatus.RUNNING) {
                    state.cancelRequested = true
                    clients.addAll(state.clients)
                    state.client?.let { clients.add(it) }
                }
            }
            publishLocked()
        }
        for (client in clients) {
            try { client.cancel() } catch (_: Exception) {}
        }
    }

    fun retryFailed(): Int {
        var retried = 0
        synchronized(lock) {
            val failed = states.filter { it.status == TransferStatus.FAILED }.sortedBy { it.id }
            if (failed.isNotEmpty()) {
                val batchId = if (hasActiveJobsLocked()) {
                    if (currentBatchId == 0) currentBatchId = 1
                    currentBatchId
                } else {
                    currentBatchId += 1
                    currentBatchId
                }
                for (job in failed) {
                    job.status = TransferStatus.QUEUED
                    job.batchId = batchId
                    job.cancelRequested = false
                    job.error = ""
                    job.bytesDone = 0
                    job.filesDone = 0
                    job.totalFiles = if (job.kind.isDirectoryKind) 0 else 1
                    job.fileCountKnown = !job.kind.isDirectoryKind
                    job.currentItem = ""
                    job.startedAt = 0
                    job.finishedAt = 0
                    job.client = null
                    job.clients.clear()
                    pending.addLast(job)
                    retried++
                }
            }
            if (retried > 0) ensureWorkersLocked()
            if (retried > 0) publishLocked()
        }
        return retried
    }

    fun clearFinished() {
        synchronized(lock) {
            val iterator = states.iterator()
            while (iterator.hasNext()) {
                val status = iterator.next().status
                if (status == TransferStatus.COMPLETED || status == TransferStatus.FAILED || status == TransferStatus.CANCELED) {
                    iterator.remove()
                }
            }
            publishLocked()
        }
    }

    private fun ensureWorkersLocked() {
        if (pending.isEmpty()) return
        val available = (MAX_PARALLEL_JOBS - workerCount).coerceAtLeast(0)
        val start = minOf(available, pending.size)
        repeat(start) {
            workerCount++
            executor.execute { workerLoop() }
        }
    }

    private fun workerLoop() {
        val session = WorkerSession()
        var accounted = false
        var notifyIdleNow = false
        try {
            while (true) {
                var active: JobState? = null
                var empty = false
                synchronized(lock) {
                    val next = pending.removeFirstOrNull()
                    if (next == null) {
                        workerCount = (workerCount - 1).coerceAtLeast(0)
                        notifyIdleNow = workerCount == 0
                        accounted = true
                        empty = true
                        publishLocked()
                    } else {
                        active = next
                        if (next.cancelRequested) {
                            next.status = TransferStatus.CANCELED
                            next.finishedAt = System.currentTimeMillis()
                            next.currentItem = ""
                            active = null
                            publishLocked()
                        } else {
                            next.status = TransferStatus.RUNNING
                            next.startedAt = System.currentTimeMillis()
                            next.finishedAt = 0
                            next.error = ""
                            next.currentItem = ""
                            next.bytesDone = 0
                            publishLocked()
                        }
                    }
                }
                if (empty) break
                val job = active ?: continue
                processJob(job, session)
            }
        } finally {
            session.close()
            if (!accounted) {
                synchronized(lock) {
                    workerCount = (workerCount - 1).coerceAtLeast(0)
                    notifyIdleNow = workerCount == 0
                    publishLocked()
                }
            }
            if (notifyIdleNow) notifyIdle()
        }
    }

    private fun processJob(job: JobState, session: WorkerSession) {
        var primary: FtpClient? = null
        var failure: String? = null
        var canceled = false
        var completed = false
        try {
            if (job.cancelRequested) throw FtpException("The operation was canceled.")
            val reused = session.takeFor(job.site)
            val created = reused ?: session.replace(job.site)
            primary = created
            synchronized(lock) {
                job.client = created
                job.clients.add(created)
            }
            if (job.cancelRequested) {
                created.cancel()
                throw FtpException("The operation was canceled.")
            }
            if (reused == null) {
                created.open()
            } else {
                // Remote folders may have been removed through the browser connection
                // since the previous queued job; do not trust its directory cache.
                created.resetDirectoryCache()
            }
            if (job.cancelRequested) {
                created.cancel()
                throw FtpException("The operation was canceled.")
            }
            executeJob(created, job)
            completed = true
            if (!job.kind.isDirectoryKind) onFileCompleted(job)
        } catch (e: Exception) {
            canceled = job.cancelRequested
            if (!canceled) {
                failure = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            }
        } finally {
            val primaryClient = primary
            val extras: List<FtpClient>
            synchronized(lock) {
                extras = job.clients.filter { it !== primaryClient }
                job.clients.clear()
            }
            for (extra in extras) {
                try { extra.close() } catch (_: Exception) {}
            }
            if (!completed || job.cancelRequested) {
                // A failed, canceled, or half-run session must not be reused for the next job.
                session.close()
            }
        }
        synchronized(lock) {
            job.client = null
            job.currentItem = ""
            job.finishedAt = System.currentTimeMillis()
            if (canceled || job.cancelRequested) {
                job.status = TransferStatus.CANCELED
                job.error = ""
            } else if (failure != null) {
                job.status = TransferStatus.FAILED
                job.error = failure ?: "Unknown error."
            } else {
                job.status = TransferStatus.COMPLETED
                job.error = ""
            }
            // Keep immediate completion updates for ordinary queues. Large batches publish
            // at the shared progress cadence; the worker's idle publish flushes the final list.
            publishIfDueLocked(force = states.size <= 32)
        }
        notifyJobFinished()
    }

    private fun executeJob(client: FtpClient, job: JobState) {
        val local = job.localFs ?: throw FtpException("The local folder is not available.")
        val progress: (Long) -> Unit = { bytes -> onProgress(job, bytes) }
        val item: (String) -> Unit = { name -> onCurrentItem(job, name) }
        when (job.kind) {
            TransferKind.UPLOAD_FILE -> client.uploadFile(local, job.localName, job.remotePath, progress)
            TransferKind.DOWNLOAD_FILE -> client.downloadFile(job.remotePath, local, job.localName, progress)
            TransferKind.UPLOAD_DIRECTORY -> executeUploadDirectory(client, job, progress, item)
            TransferKind.DOWNLOAD_DIRECTORY -> executeDownloadDirectory(client, job, progress, item)
        }
    }

    private fun executeUploadDirectory(
        client: FtpClient,
        job: JobState,
        progress: (Long) -> Unit,
        currentItem: (String) -> Unit
    ) {
        val local = job.localFs ?: throw FtpException("The local folder is not available.")
        val root = local.childDirectory(job.localName)
        val tasks = ArrayList<UploadFileTask>()
        collectUploadTasks(client, root, job.remotePath, "", 0, tasks)
        onTotalFiles(job, tasks.size)
        runFolderTasks(
            job = job,
            primary = client,
            tasks = tasks,
            nameOf = { it.relativeName },
            transfer = { worker, task ->
                worker.uploadFile(task.directory, task.name, task.remotePath, progress)
            },
            currentItem = currentItem
        )
    }

    private fun executeDownloadDirectory(
        client: FtpClient,
        job: JobState,
        progress: (Long) -> Unit,
        currentItem: (String) -> Unit
    ) {
        val local = job.localFs ?: throw FtpException("The local folder is not available.")
        val target = try {
            local.childDirectory(job.localName)
        } catch (_: IOException) {
            local.createDirectory(job.localName)
            local.childDirectory(job.localName)
        }
        val tasks = ArrayList<DownloadFileTask>()
        collectDownloadTasks(client, job.remotePath, target, "", 0, tasks)
        onTotalFiles(job, tasks.size)
        runFolderTasks(
            job = job,
            primary = client,
            tasks = tasks,
            nameOf = { it.relativeName },
            transfer = { worker, task ->
                worker.downloadFile(task.remotePath, task.target, task.localName, progress)
            },
            currentItem = currentItem
        )
    }

    private fun collectUploadTasks(
        client: FtpClient,
        sourceDirectory: LocalFs,
        remoteDirectory: String,
        relativeDirectory: String,
        depth: Int,
        tasks: MutableList<UploadFileTask>
    ) {
        if (depth > FtpClient.MAX_TREE_DEPTH) {
            throw IOException("The local folder tree is too deep to upload safely.")
        }
        client.ensureDirectory(remoteDirectory)
        val entries = sourceDirectory.listEntries()
        val files = entries.filter { !it.isDirectory }.sortedBy { it.name.lowercase() }
        val folders = entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        for (entry in files) {
            if (!FtpPaths.isValidRemoteName(entry.name)) continue
            tasks.add(
                UploadFileTask(
                    directory = sourceDirectory,
                    name = entry.name,
                    remotePath = FtpPaths.combineRemotePath(remoteDirectory, entry.name),
                    relativeName = combineRelativeName(relativeDirectory, entry.name)
                )
            )
        }
        for (entry in folders) {
            if (!FtpPaths.isValidRemoteName(entry.name)) continue
            val child = try {
                sourceDirectory.childDirectory(entry.name)
            } catch (_: IOException) {
                continue
            }
            collectUploadTasks(
                client,
                child,
                FtpPaths.combineRemoteDirectory(remoteDirectory, entry.name),
                combineRelativeName(relativeDirectory, entry.name),
                depth + 1,
                tasks
            )
        }
    }

    private fun collectDownloadTasks(
        client: FtpClient,
        remoteDirectory: String,
        targetDirectory: LocalFs,
        relativeDirectory: String,
        depth: Int,
        tasks: MutableList<DownloadFileTask>
    ) {
        if (depth > FtpClient.MAX_TREE_DEPTH) {
            throw IOException("The remote folder tree is too deep to download safely.")
        }
        val entries = client.list(remoteDirectory, includeHidden = true)
            .sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
        for (entry in entries) {
            if (!FtpPaths.isValidRemoteName(entry.name)) continue
            val safeName = FtpPaths.sanitizeLocalFileName(entry.name)
            if (entry.isDirectory) {
                val child = try {
                    targetDirectory.childDirectory(safeName)
                } catch (_: IOException) {
                    targetDirectory.createDirectory(safeName)
                    targetDirectory.childDirectory(safeName)
                }
                collectDownloadTasks(
                    client,
                    FtpPaths.combineRemoteDirectory(remoteDirectory, entry.name),
                    child,
                    combineRelativeName(relativeDirectory, safeName),
                    depth + 1,
                    tasks
                )
            } else {
                tasks.add(
                    DownloadFileTask(
                        remotePath = FtpPaths.combineRemotePath(remoteDirectory, entry.name),
                        target = targetDirectory,
                        localName = safeName,
                        relativeName = combineRelativeName(relativeDirectory, safeName)
                    )
                )
            }
        }
    }

    private fun <T> runFolderTasks(
        job: JobState,
        primary: FtpClient,
        tasks: List<T>,
        nameOf: (T) -> String,
        transfer: (FtpClient, T) -> Unit,
        currentItem: (String) -> Unit
    ) {
        if (tasks.isEmpty()) return
        val queue = ConcurrentLinkedQueue(tasks)
        val failure = AtomicReference<Throwable?>(null)
        val stopped = AtomicBoolean(false)

        fun work(worker: FtpClient) {
            while (!stopped.get()) {
                if (job.cancelRequested) break
                val task = queue.poll() ?: break
                try {
                    currentItem(nameOf(task))
                    transfer(worker, task)
                    onFileCompleted(job)
                } catch (t: Throwable) {
                    if (failure.compareAndSet(null, t)) stopped.set(true)
                    break
                }
            }
        }

        var extra: FtpClient? = null
        var extraThread: Thread? = null
        if (tasks.size > 1 && !job.cancelRequested) {
            val candidate = try {
                clientFactory(job.site)
            } catch (_: Exception) {
                null
            }
            if (candidate != null) {
                registerClient(job, candidate)
                val opened = try {
                    candidate.open()
                    true
                } catch (_: Exception) {
                    false
                }
                if (opened && !job.cancelRequested) {
                    extra = candidate
                    extraThread = Thread({
                        try {
                            work(candidate)
                        } catch (t: Throwable) {
                            if (failure.compareAndSet(null, t)) stopped.set(true)
                        } finally {
                            unregisterClient(job, candidate)
                            try { candidate.close() } catch (_: Exception) {}
                        }
                    }, "PowerFTP folder transfer").apply {
                        isDaemon = true
                        start()
                    }
                } else {
                    unregisterClient(job, candidate)
                    try { candidate.close() } catch (_: Exception) {}
                }
            }
        }
        try {
            work(primary)
        } catch (t: Throwable) {
            if (failure.compareAndSet(null, t)) stopped.set(true)
        } finally {
            if (failure.get() != null) {
                extra?.let { try { it.cancel() } catch (_: Exception) {} }
            }
            try {
                extraThread?.join()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        failure.get()?.let { throw it }
    }

    private fun registerClient(job: JobState, client: FtpClient) {
        synchronized(lock) { job.clients.add(client) }
    }

    private fun unregisterClient(job: JobState, client: FtpClient) {
        synchronized(lock) { job.clients.remove(client) }
    }

    private data class UploadFileTask(
        val directory: LocalFs,
        val name: String,
        val remotePath: String,
        val relativeName: String
    )

    private data class DownloadFileTask(
        val remotePath: String,
        val target: LocalFs,
        val localName: String,
        val relativeName: String
    )

    private fun combineRelativeName(directory: String, name: String): String =
        if (directory.isEmpty()) name else "$directory/$name"

    private fun onProgress(job: JobState, bytes: Long) {
        synchronized(lock) {
            job.bytesDone += bytes
            publishIfDueLocked()
        }
    }

    private fun onTotalFiles(job: JobState, total: Int) {
        synchronized(lock) {
            job.totalFiles = total.coerceAtLeast(0)
            job.fileCountKnown = true
            publishLocked()
        }
    }

    private fun onFileCompleted(job: JobState) {
        synchronized(lock) {
            job.filesDone += 1
            publishIfDueLocked()
        }
    }

    private fun onCurrentItem(job: JobState, name: String) {
        synchronized(lock) {
            job.currentItem = name
            publishIfDueLocked()
        }
    }

    private fun publishIfDueLocked(force: Boolean = false) {
        val now = System.nanoTime()
        if (force || now - lastProgressPublish >= PROGRESS_PUBLISH_INTERVAL_NS) {
            lastProgressPublish = now
            publishLocked()
        }
    }

    private fun publishLocked() {
        _jobs.value = states.map { it.snapshot() }
    }

    private fun notifyJobFinished() {
        try { onJobFinished?.invoke() } catch (_: Exception) {}
    }

    private fun notifyIdle() {
        try { onIdle?.invoke() } catch (_: Exception) {}
    }

    override fun close() {
        cancelAll()
        executor.shutdownNow()
    }
}
