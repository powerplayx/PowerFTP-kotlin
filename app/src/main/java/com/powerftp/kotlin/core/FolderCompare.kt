package com.powerftp.kotlin.core

import java.io.File
import java.io.IOException
import kotlin.math.abs

enum class CompareStatus(val label: String) {
    SAME("Same"),
    LOCAL_ONLY("Local only"),
    REMOTE_ONLY("Remote only"),
    LOCAL_NEWER("Local newer"),
    REMOTE_NEWER("Remote newer"),
    TYPE_MISMATCH("Type conflict")
}

/** One non-identical item found by [FolderCompareScanner]. */
data class FolderCompareEntry(
    val relativePath: String,
    val status: CompareStatus,
    val localExists: Boolean = false,
    val remoteExists: Boolean = false,
    val localIsDirectory: Boolean = false,
    val remoteIsDirectory: Boolean = false,
    val localSize: Long = 0,
    val remoteSize: Long = 0,
    val localModified: Long = 0,
    val remoteModified: Long = 0
)

data class FolderCompareResult(
    val localRootLabel: String,
    val remoteRoot: String,
    val entries: List<FolderCompareEntry>,
    val totalCompared: Int,
    val sameCount: Int
) {
    val differenceCount: Int get() = entries.size
    fun count(status: CompareStatus): Int = entries.count { it.status == status }
}

enum class CompareSyncDirection { UPLOAD, DOWNLOAD }

enum class ComparePlanKind {
    UPLOAD_FILE,
    DOWNLOAD_FILE,
    CREATE_REMOTE_DIR,
    CREATE_LOCAL_DIR,
    DELETE_REMOTE,
    DELETE_LOCAL
}

/**
 * A queued compare action. Local and remote relative paths are kept separately because
 * remote names may need sanitizing before they become local file names.
 */
data class ComparePlanItem(
    val kind: ComparePlanKind,
    val relativePath: String,
    val localRelativePath: String,
    val remoteRelativePath: String,
    val isDirectory: Boolean,
    val size: Long
)

data class ComparePlan(
    val direction: CompareSyncDirection,
    val deleteExtras: Boolean,
    val items: List<ComparePlanItem>,
    val conflictCount: Int
) {
    fun countKind(kind: ComparePlanKind): Int = items.count { it.kind == kind }
    val actionCount: Int
        get() = items.count {
            it.kind == ComparePlanKind.UPLOAD_FILE ||
                it.kind == ComparePlanKind.DOWNLOAD_FILE ||
                it.kind == ComparePlanKind.CREATE_REMOTE_DIR ||
                it.kind == ComparePlanKind.CREATE_LOCAL_DIR
        }
    val deletionCount: Int
        get() = items.count {
            it.kind == ComparePlanKind.DELETE_REMOTE || it.kind == ComparePlanKind.DELETE_LOCAL
        }
}

class CompareCancelledException : IOException("The folder comparison was cancelled.")

/**
 * Recursively scans a local [LocalFs] root and a remote folder, then compares file sizes
 * and timestamps. Type mismatches are reported but never made actionable by a plan.
 */
class FolderCompareScanner(
    private val localRoot: LocalFs,
    remoteRoot: String,
    private val site: SiteProfile,
    private val clientFactory: (SiteProfile) -> FtpClient = { FtpClient(it) }
) {
    private data class Snapshot(
        val relativePath: String,
        val isDirectory: Boolean,
        val size: Long,
        val modified: Long
    )

    private val normalizedRemoteRoot = FtpPaths.normalizeRemoteDirectory(remoteRoot)
    @Volatile private var cancelRequested = false
    @Volatile private var processedCount = 0
    @Volatile private var activeClient: FtpClient? = null

    fun requestCancel() {
        cancelRequested = true
        try { activeClient?.cancel() } catch (_: Exception) {}
    }

    fun progress(): Int = processedCount

    @Throws(IOException::class)
    fun scan(onProgress: (Int) -> Unit = {}): FolderCompareResult {
        val localItems = LinkedHashMap<String, Snapshot>()
        scanLocalDirectory(localRoot, "", 0, localItems, onProgress)
        throwIfCancelled()

        val remoteItems = LinkedHashMap<String, Snapshot>()
        val client = clientFactory(site.cloneSite())
        activeClient = client
        try {
            client.open()
            try {
                scanRemoteDirectory(client, normalizedRemoteRoot, "", 0, remoteItems, onProgress)
            } catch (e: Exception) {
                if (cancelRequested) throw CompareCancelledException()
                throw e
            }
        } finally {
            activeClient = null
            try { client.close() } catch (_: Exception) {}
        }
        throwIfCancelled()

        val entries = ArrayList<FolderCompareEntry>()
        var compared = 0
        var same = 0
        val allPaths = (localItems.keys + remoteItems.keys).sorted()
        for (path in allPaths) {
            throwIfCancelled()
            val local = localItems[path]
            val remote = remoteItems[path]
            val status = when {
                local != null && remote != null -> comparePair(local, remote)
                local != null -> CompareStatus.LOCAL_ONLY
                else -> CompareStatus.REMOTE_ONLY
            }
            compared++
            if (status == CompareStatus.SAME) {
                same++
            } else {
                entries.add(
                    FolderCompareEntry(
                        relativePath = path,
                        status = status,
                        localExists = local != null,
                        remoteExists = remote != null,
                        localIsDirectory = local?.isDirectory == true,
                        remoteIsDirectory = remote?.isDirectory == true,
                        localSize = local?.size ?: 0L,
                        remoteSize = remote?.size ?: 0L,
                        localModified = local?.modified ?: 0L,
                        remoteModified = remote?.modified ?: 0L
                    )
                )
            }
        }
        return FolderCompareResult(
            localRootLabel = localRoot.displayPath,
            remoteRoot = normalizedRemoteRoot,
            entries = entries,
            totalCompared = compared,
            sameCount = same
        )
    }

    private fun throwIfCancelled() {
        if (cancelRequested || Thread.currentThread().isInterrupted) throw CompareCancelledException()
    }

    private fun tick(onProgress: (Int) -> Unit) {
        processedCount++
        onProgress(processedCount)
    }

    private fun scanLocalDirectory(
        directory: LocalFs,
        relativeDirectory: String,
        depth: Int,
        items: MutableMap<String, Snapshot>,
        onProgress: (Int) -> Unit
    ) {
        throwIfCancelled()
        if (depth > FtpClient.MAX_TREE_DEPTH) {
            throw IOException("The local folder tree is too deep to compare.")
        }
        val entries = directory.listEntries().sortedBy { it.name }
        for (entry in entries) {
            throwIfCancelled()
            if (!FtpPaths.isValidRemoteName(entry.name) || isCompareTempName(entry.name)) continue
            if (isLocalSymlink(directory, entry.name)) continue
            val relative = if (relativeDirectory.isEmpty()) entry.name else "$relativeDirectory/${entry.name}"
            items.putIfAbsent(
                relative,
                Snapshot(relative, entry.isDirectory, if (entry.isDirectory) 0L else entry.size, entry.modified)
            )
            tick(onProgress)
            if (entry.isDirectory) {
                val child = try {
                    directory.childDirectory(entry.name)
                } catch (e: IOException) {
                    if (cancelRequested) throw CompareCancelledException()
                    throw IOException("Could not read the local folder $relative: ${e.message}", e)
                }
                scanLocalDirectory(child, relative, depth + 1, items, onProgress)
            }
        }
    }

    private fun isLocalSymlink(directory: LocalFs, name: String): Boolean {
        val parent = directory.fileDirectory ?: return false
        return try {
            val candidate = File(parent, name)
            candidate.canonicalPath != File(parent.canonicalFile, name).path
        } catch (_: Exception) {
            true
        }
    }

    private fun scanRemoteDirectory(
        client: FtpClient,
        remoteDirectory: String,
        relativeDirectory: String,
        depth: Int,
        items: MutableMap<String, Snapshot>,
        onProgress: (Int) -> Unit
    ) {
        throwIfCancelled()
        if (depth > FtpClient.MAX_TREE_DEPTH) {
            throw IOException("The remote folder tree is too deep to compare.")
        }
        val entries = client.list(remoteDirectory, includeHidden = true).sortedBy { it.name }
        for (entry in entries) {
            throwIfCancelled()
            if (!FtpPaths.isValidRemoteName(entry.name) || isCompareTempName(entry.name)) continue
            val relative = if (relativeDirectory.isEmpty()) entry.name else "$relativeDirectory/${entry.name}"
            items.putIfAbsent(
                relative,
                Snapshot(relative, entry.isDirectory, if (entry.isDirectory) 0L else entry.size, entry.modified)
            )
            tick(onProgress)
            if (entry.isDirectory) {
                scanRemoteDirectory(
                    client,
                    FtpPaths.combineRemoteDirectory(remoteDirectory, entry.name),
                    relative,
                    depth + 1,
                    items,
                    onProgress
                )
            }
        }
    }

    private fun comparePair(local: Snapshot, remote: Snapshot): CompareStatus {
        if (local.isDirectory && remote.isDirectory) return CompareStatus.SAME
        if (local.isDirectory != remote.isDirectory) return CompareStatus.TYPE_MISMATCH
        val delta = abs(local.modified - remote.modified)
        if (local.size == remote.size && delta <= TIME_TOLERANCE_MS) return CompareStatus.SAME
        if (delta <= TIME_TOLERANCE_MS) {
            return when {
                local.size > remote.size -> CompareStatus.LOCAL_NEWER
                local.size < remote.size -> CompareStatus.REMOTE_NEWER
                else -> CompareStatus.SAME
            }
        }
        return if (local.modified > remote.modified) CompareStatus.LOCAL_NEWER else CompareStatus.REMOTE_NEWER
    }

    companion object {
        const val TIME_TOLERANCE_MS = 2_000L
    }
}

/**
 * Builds the sync plan. Upload/download always make the chosen side win, including
 * overwriting files that are newer on the other side. Extras are deleted only when
 * explicitly requested; deleting a folder prunes its descendant actions. Type conflicts
 * are counted but never included.
 */
fun buildComparePlan(
    result: FolderCompareResult,
    direction: CompareSyncDirection,
    deleteExtras: Boolean
): ComparePlan {
    val items = ArrayList<ComparePlanItem>()
    val deletedRemoteDirs = ArrayList<String>()
    val deletedLocalDirs = ArrayList<String>()
    val conflictPaths = ArrayList<String>()
    var conflicts = 0

    fun isUnder(relative: String, directories: List<String>): Boolean =
        directories.any { relative.startsWith("$it/") }

    fun localSafe(relative: String): String =
        relative.split('/').joinToString("/") { FtpPaths.sanitizeLocalFileName(it) }

    for (entry in result.entries.sortedBy { it.relativePath }) {
        if (entry.status == CompareStatus.TYPE_MISMATCH) {
            conflicts++
            conflictPaths.add(entry.relativePath)
            continue
        }
        // A type conflict is resolved manually as a unit; do not try to create or copy
        // children through a path that is a file on the other side.
        if (conflictPaths.any { entry.relativePath.startsWith("$it/") }) {
            continue
        }
        val localRelative = entry.relativePath
        val remoteRelative = entry.relativePath
        if (direction == CompareSyncDirection.UPLOAD) {
            when (entry.status) {
                CompareStatus.LOCAL_ONLY -> {
                    val kind = if (entry.localIsDirectory) {
                        ComparePlanKind.CREATE_REMOTE_DIR
                    } else {
                        ComparePlanKind.UPLOAD_FILE
                    }
                    val size = if (entry.localIsDirectory) 0L else entry.localSize
                    items.add(
                        ComparePlanItem(kind, entry.relativePath, localRelative, remoteRelative,
                            entry.localIsDirectory, size)
                    )
                }
                CompareStatus.REMOTE_ONLY -> {
                    if (deleteExtras && !isUnder(entry.relativePath, deletedRemoteDirs)) {
                        items.add(
                            ComparePlanItem(
                                ComparePlanKind.DELETE_REMOTE,
                                entry.relativePath,
                                localRelative,
                                remoteRelative,
                                entry.remoteIsDirectory,
                                0L
                            )
                        )
                        if (entry.remoteIsDirectory) deletedRemoteDirs.add(entry.relativePath)
                    }
                }
                CompareStatus.LOCAL_NEWER, CompareStatus.REMOTE_NEWER -> {
                    if (!entry.localIsDirectory && !entry.remoteIsDirectory) {
                        items.add(
                            ComparePlanItem(
                                ComparePlanKind.UPLOAD_FILE,
                                entry.relativePath,
                                localRelative,
                                remoteRelative,
                                false,
                                entry.localSize
                            )
                        )
                    }
                }
                else -> Unit
            }
        } else {
            when (entry.status) {
                CompareStatus.REMOTE_ONLY -> {
                    val kind = if (entry.remoteIsDirectory) {
                        ComparePlanKind.CREATE_LOCAL_DIR
                    } else {
                        ComparePlanKind.DOWNLOAD_FILE
                    }
                    val size = if (entry.remoteIsDirectory) 0L else entry.remoteSize
                    items.add(
                        ComparePlanItem(
                            kind,
                            entry.relativePath,
                            localSafe(entry.relativePath),
                            remoteRelative,
                            entry.remoteIsDirectory,
                            size
                        )
                    )
                }
                CompareStatus.LOCAL_ONLY -> {
                    if (deleteExtras && !isUnder(entry.relativePath, deletedLocalDirs)) {
                        items.add(
                            ComparePlanItem(
                                ComparePlanKind.DELETE_LOCAL,
                                entry.relativePath,
                                localRelative,
                                remoteRelative,
                                entry.localIsDirectory,
                                0L
                            )
                        )
                        if (entry.localIsDirectory) deletedLocalDirs.add(entry.relativePath)
                    }
                }
                CompareStatus.LOCAL_NEWER, CompareStatus.REMOTE_NEWER -> {
                    if (!entry.localIsDirectory && !entry.remoteIsDirectory) {
                        items.add(
                            ComparePlanItem(
                                ComparePlanKind.DOWNLOAD_FILE,
                                entry.relativePath,
                                localSafe(entry.relativePath),
                                remoteRelative,
                                false,
                                entry.remoteSize
                            )
                        )
                    }
                }
                else -> Unit
            }
        }
    }
    return ComparePlan(direction, deleteExtras, items, conflicts)
}
