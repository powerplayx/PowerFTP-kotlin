package com.powerftp.kotlin.core

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

data class SafNode(val docId: String, val name: String)

/** Identifies a local folder, either a real filesystem folder or a mounted SAF tree folder. */
sealed interface LocalLocation {
    data class FileDir(val path: String) : LocalLocation
    data class SafDir(val treeUri: String, val treeLabel: String, val chain: List<SafNode>) : LocalLocation
}

/**
 * A write that can be completed atomically. Downloads write into a temporary file and
 * commit it only after the network transfer has finished successfully.
 */
interface LocalWriteHandle {
    val output: OutputStream
    /** Bytes already present in the partial target when this handle was opened. */
    val startOffset: Long get() = 0L
    fun commit()
    fun abort()
    /**
     * Closes the handle without committing or discarding a resumable download part.
     * Stores that cannot resume fall back to [abort].
     */
    fun preserve() = abort()
}

/**
 * Abstraction over a folder on the device. The FTP client and transfer queue use this
 * interface, so the same code works with app storage files and SAF document trees.
 */
interface LocalFs {
    val location: LocalLocation
    val displayPath: String

    /** The real directory when this is a filesystem-backed location; null for SAF. */
    val fileDirectory: File?

    fun listEntries(): List<FileEntry>
    /** Metadata for one direct child when the store can provide it more cheaply than listing. */
    fun statEntry(name: String): FileEntry? = listEntries().firstOrNull { it.name == name }
    fun openInput(name: String): InputStream
    fun openWrite(name: String): LocalWriteHandle
    /**
     * Whether downloads to this store can continue an existing partial file in place.
     * File-backed folders support this; SAF document providers may reject append mode, so
     * their implementation deliberately uses the atomic full-download fallback.
     */
    val supportsResumableDownloads: Boolean get() = false
    /** Size of an existing resumable download part, or zero when there is none. */
    fun partialDownloadSize(name: String): Long = 0L
    /** Returns the offset at which a resumable download may actually continue. */
    fun resumableDownloadOffset(name: String, desiredOffset: Long): Long = 0L
    /** Opens the target for a resumed download at [offset], or starts a fresh one. */
    fun openDownloadWrite(name: String, offset: Long): LocalWriteHandle = openWrite(name)
    fun createDirectory(name: String)
    fun deleteEntry(name: String, recursive: Boolean)
    fun renameEntry(oldName: String, newName: String)
    fun childDirectory(name: String): LocalFs
    fun parentDirectory(): LocalFs?
}

/** Filesystem-backed local folder, confined to a canonical root directory. */
class FileLocalFs(directory: File, rootDirectory: File) : LocalFs {
    private val root: File = rootDirectory.canonicalFile
    private val rootPrefix: String = root.path + File.separator
    private val dir: File

    init {
        val canonical = directory.canonicalFile
        if (!isInside(canonical, root)) throw IOException("The folder is outside the local storage area.")
        if (!canonical.isDirectory) throw IOException("The local folder does not exist: ${canonical.path}")
        dir = canonical
    }

    override val location: LocalLocation = LocalLocation.FileDir(dir.path)
    override val displayPath: String get() = dir.path
    override val fileDirectory: File get() = dir
    override val supportsResumableDownloads: Boolean = true

    override fun listEntries(): List<FileEntry> {
        val children = dir.listFiles() ?: throw IOException("Cannot read local folder: ${dir.path}")
        val result = ArrayList<FileEntry>(children.size)
        for (child in children) {
            if (child.name == "." || child.name == "..") continue
            val entry = try {
                FileEntry(
                    name = child.name,
                    isDirectory = child.isDirectory,
                    size = if (child.isDirectory) 0L else child.length(),
                    modified = child.lastModified(),
                    isHidden = child.name.startsWith(".")
                )
            } catch (_: SecurityException) {
                continue
            }
            result.add(entry)
        }
        return result
    }

    override fun statEntry(name: String): FileEntry? {
        if (!FtpPaths.isValidRemoteName(name)) return null
        val child = rawChild(name)
        if (!child.exists() || isSymbolicLink(child)) return null
        return try {
            FileEntry(
                name = child.name,
                isDirectory = child.isDirectory,
                size = if (child.isDirectory) 0L else child.length(),
                modified = child.lastModified(),
                isHidden = child.name.startsWith(".")
            )
        } catch (_: SecurityException) {
            null
        }
    }

    override fun openInput(name: String): InputStream {
        val child = resolveExisting(name)
        if (!child.isFile) throw IOException("The selected item is not a file: $name")
        return FileInputStream(child)
    }

    override fun openWrite(name: String): LocalWriteHandle {
        requireLocalName(name)
        val target = rawChild(name)
        if (target.exists() && target.isDirectory) {
            throw IOException("A local folder with the same name already exists: $name")
        }
        val temp = File(dir, ".powerftp-${UUID.randomUUID()}.part")
        return fileWriteHandle(name, target, temp, appendOffset = 0L, deleteOnAbort = true)
    }

    override fun partialDownloadSize(name: String): Long {
        requireLocalName(name)
        val temp = downloadPart(name)
        return try {
            if (temp.isFile && !isSymbolicLink(temp)) temp.length() else 0L
        } catch (_: SecurityException) {
            0L
        }
    }

    override fun resumableDownloadOffset(name: String, desiredOffset: Long): Long {
        if (desiredOffset <= 0) return 0L
        return if (partialDownloadSize(name) == desiredOffset) desiredOffset else 0L
    }

    override fun openDownloadWrite(name: String, offset: Long): LocalWriteHandle {
        requireLocalName(name)
        val target = rawChild(name)
        if (target.exists() && target.isDirectory) {
            throw IOException("A local folder with the same name already exists: $name")
        }
        val temp = downloadPart(name)
        if (temp.exists() && isSymbolicLink(temp)) {
            throw IOException("The partial download is a link, which is not allowed in local storage.")
        }
        val start = if (offset > 0 && temp.isFile && temp.length() == offset) offset else 0L
        return fileWriteHandle(name, target, temp, appendOffset = start, deleteOnAbort = true)
    }

    private fun downloadPart(name: String): File = File(dir, name + DOWNLOAD_PART_SUFFIX)

    private fun fileWriteHandle(
        name: String,
        target: File,
        temp: File,
        appendOffset: Long,
        deleteOnAbort: Boolean
    ): LocalWriteHandle {
        val stream = FileOutputStream(temp, appendOffset > 0)
        return object : LocalWriteHandle {
            private var finished = false
            override val output: OutputStream = stream
            override val startOffset: Long = appendOffset

            override fun commit() {
                if (finished) return
                finished = true
                try {
                    stream.flush()
                    stream.close()
                    if (target.exists() && !target.delete()) {
                        throw IOException("Could not replace the existing local file: $name")
                    }
                    if (!temp.renameTo(target)) {
                        throw IOException("Could not finalize the downloaded file: $name")
                    }
                } catch (e: Exception) {
                    try { temp.delete() } catch (_: Exception) {}
                    throw if (e is IOException) e else IOException(e.message, e)
                }
            }

            override fun abort() {
                if (finished) return
                finished = true
                try { stream.close() } catch (_: Exception) {}
                if (deleteOnAbort) try { temp.delete() } catch (_: Exception) {}
            }

            override fun preserve() {
                if (finished) return
                finished = true
                try {
                    stream.flush()
                    stream.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun createDirectory(name: String) {
        requireLocalName(name)
        val target = rawChild(name)
        if (target.exists()) throw IOException("An item named \"$name\" already exists.")
        if (!target.mkdir()) throw IOException("Could not create the folder \"$name\".")
    }

    override fun deleteEntry(name: String, recursive: Boolean) {
        val target = resolveExisting(name, allowLink = true)
        if (target.isDirectory && !isSymbolicLink(target)) {
            if (!recursive) {
                val children = target.listFiles()
                if (children != null && children.isNotEmpty()) throw IOException("The folder is not empty: $name")
                if (!target.delete()) throw IOException("Could not delete the folder \"$name\".")
                return
            }
            deleteRecursively(target)
        } else if (!target.delete()) {
            throw IOException("Could not delete \"$name\".")
        }
    }

    override fun renameEntry(oldName: String, newName: String) {
        requireLocalName(oldName)
        requireLocalName(newName)
        val source = resolveExisting(oldName, allowLink = true)
        val target = rawChild(newName)
        if (target.exists()) throw IOException("An item named \"$newName\" already exists.")
        if (!source.renameTo(target)) throw IOException("Could not rename \"$oldName\" to \"$newName\".")
    }

    override fun childDirectory(name: String): LocalFs {
        requireLocalName(name)
        val child = rawChild(name)
        if (isSymbolicLink(child)) throw IOException("Links are not allowed inside the local storage area.")
        if (!child.isDirectory) throw IOException("The folder does not exist: $name")
        return FileLocalFs(child, root)
    }

    override fun parentDirectory(): LocalFs? {
        if (dir == root) return null
        val parent = dir.parentFile ?: return null
        return try {
            if (!parent.canonicalFile.isDirectory || !isInside(parent.canonicalFile, root)) null
            else FileLocalFs(parent, root)
        } catch (_: Exception) {
            null
        }
    }

    private fun deleteRecursively(target: File) {
        val children = target.listFiles()
        if (children != null) {
            for (child in children) {
                if (isSymbolicLink(child)) {
                    if (!child.delete()) throw IOException("Could not delete \"${child.name}\".")
                } else if (child.isDirectory) {
                    deleteRecursively(child)
                } else if (!child.delete()) {
                    throw IOException("Could not delete \"${child.name}\".")
                }
            }
        }
        if (!target.delete()) throw IOException("Could not delete the folder \"${target.name}\".")
    }

    private fun rawChild(name: String): File {
        requireLocalName(name)
        val child = File(dir, name)
        if (child.parentFile?.canonicalFile != dir) throw IOException("Invalid item name.")
        return child
    }

    private fun resolveExisting(name: String, allowLink: Boolean = false): File {
        val child = rawChild(name)
        if (!child.exists()) throw IOException("The local item does not exist: $name")
        var canonical = child.canonicalFile
        if (!isInside(canonical, root)) throw IOException("The local item is outside the storage area.")
        if (!allowLink && isSymbolicLink(child)) throw IOException("Links are not allowed inside the local storage area.")
        return child
    }

    private fun isSymbolicLink(file: File): Boolean {
        return try {
            val parentCanonical = file.parentFile?.canonicalFile ?: return true
            val expected = File(parentCanonical, file.name).path
            file.canonicalPath != expected
        } catch (_: Exception) {
            true
        }
    }

    private fun requireLocalName(name: String) {
        if (!FtpPaths.isValidRemoteName(name)) throw IOException("The item name is not valid.")
    }

    private fun isInside(candidate: File, rootDir: File): Boolean =
        candidate.path == rootDir.path || candidate.path.startsWith(rootPrefix)
}
