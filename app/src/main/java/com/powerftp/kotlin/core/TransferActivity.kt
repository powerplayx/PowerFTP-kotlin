package com.powerftp.kotlin.core

/**
 * Names of rows in the currently visible pane that belong to running transfer targets.
 *
 * Uploads animate remote rows; downloads animate local rows. A directory row is active
 * when an active target is the same directory or is inside it, so ancestor folders of
 * active files are highlighted too. Temporary local download files use the
 * `.pftmp` name used for resumable downloads or the `.powerftp-*.part` staging
 * name used by stores that cannot resume in place.
 */
fun activeTransferRowNames(
    entries: List<FileEntry>,
    currentPath: String,
    local: Boolean,
    jobs: List<TransferJob>
): Set<String> {
    val activeJobs = jobs.filter { it.status == TransferStatus.RUNNING }
    if (activeJobs.isEmpty()) return emptySet()

    val remoteTargets = ArrayList<String>()
    val localTargets = ArrayList<String>()
    val localDownloadRoots = ArrayList<String>()

    for (job in activeJobs) {
        when (job.kind) {
            TransferKind.UPLOAD_FILE -> {
                remoteTargets.add(FtpPaths.normalizeRemoteFile(job.remotePath))
            }
            TransferKind.UPLOAD_DIRECTORY -> {
                val root = FtpPaths.normalizeRemoteDirectory(job.remotePath)
                remoteTargets.add(root)
                if (job.currentItem.isNotBlank()) {
                    remoteTargets.add(
                        FtpPaths.normalizeRemoteFile(root + job.currentItem.replace('\\', '/').trimStart('/'))
                    )
                }
            }
            TransferKind.DOWNLOAD_FILE -> {
                val directory = job.localFs?.displayPath ?: continue
                val directoryPath = normalizeLocalPath(directory)
                localTargets.add(combineLocalPath(directoryPath, job.localName))
                localDownloadRoots.add(directoryPath)
            }
            TransferKind.DOWNLOAD_DIRECTORY -> {
                val parent = job.localFs?.displayPath ?: continue
                val root = combineLocalPath(normalizeLocalPath(parent), job.localName)
                localTargets.add(root)
                if (job.currentItem.isNotBlank()) {
                    localTargets.add(combineLocalPath(root, job.currentItem))
                }
                localDownloadRoots.add(root)
            }
        }
    }

    val targets = if (local) localTargets else remoteTargets
    val current = if (local) normalizeLocalPath(currentPath) else FtpPaths.normalizeRemoteDirectory(currentPath)
    val temporaryDownloadVisible = local && localDownloadRoots.any {
        sameOrInside(current, it, local = true)
    }

    val result = LinkedHashSet<String>()
    for (entry in entries) {
        val rowPath = if (local) {
            combineLocalPath(current, entry.name)
        } else {
            FtpPaths.normalizeRemoteDirectory(current + entry.name)
        }
        val targetMatch = targets.any { target ->
            if (entry.isDirectory) {
                sameOrInside(target, rowPath, local)
            } else {
                pathsEqual(target, rowPath, local)
            }
        }
        val tempMatch = temporaryDownloadVisible && isLocalTransferTempName(entry.name)
        if (targetMatch || tempMatch) result.add(entry.name)
    }
    return result
}

private fun isLocalTransferTempName(name: String): Boolean =
    isCompareTempName(name)

private fun normalizeLocalPath(path: String): String {
    var value = path.trim().replace('\\', '/').trimEnd('/')
    if (value.isEmpty()) value = "/"
    if (value.length == 2 && value[1] == ':') value += "/"
    return if (isWindowsPath(value)) value.lowercase() else value
}

private fun combineLocalPath(directory: String, name: String): String {
    val base = normalizeLocalPath(directory)
    val child = name.replace('\\', '/').trimStart('/')
    val result = if (base == "/") "/$child" else "$base/$child"
    return normalizeLocalPath(result)
}

private fun isWindowsPath(path: String): Boolean =
    path.length >= 2 && path[1] == ':' && path[0].isLetter()

private fun pathsEqual(a: String, b: String, local: Boolean): Boolean {
    val left = if (local) normalizeLocalPath(a) else FtpPaths.normalizeRemoteFile(a)
    val right = if (local) normalizeLocalPath(b) else FtpPaths.normalizeRemoteFile(b)
    return left == right
}

private fun sameOrInside(child: String, parent: String, local: Boolean = false): Boolean {
    val c = if (local) normalizeLocalPath(child) else FtpPaths.normalizeRemoteDirectory(child)
    val p = if (local) normalizeLocalPath(parent) else FtpPaths.normalizeRemoteDirectory(parent)
    if (c == p) return true
    val prefix = if (p.endsWith("/")) p else "$p/"
    return c.startsWith(prefix)
}
