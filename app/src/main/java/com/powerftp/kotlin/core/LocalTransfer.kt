package com.powerftp.kotlin.core

import java.io.IOException

/**
 * Whole-folder local copy/move operations. The same implementation works for
 * filesystem and SAF folders because all access goes through [LocalFs].
 */
object LocalTransferEngine {
    private const val BUFFER_SIZE = 65_536
    private const val MAX_DEPTH = 64

    fun copyEntries(sourceDirectory: LocalFs, entries: List<FileEntry>, destinationDirectory: LocalFs) {
        val existingByLowerName = destinationDirectory.listEntries()
            .associateBy { it.name.lowercase() }
        for (entry in entries) {
            val existing = existingByLowerName[entry.name.lowercase()]
            if (existing != null) {
                destinationDirectory.deleteEntry(existing.name, recursive = true)
            }
            copyItem(sourceDirectory, entry.name, entry.isDirectory, destinationDirectory, 0)
        }
    }

    fun moveEntries(sourceDirectory: LocalFs, entries: List<FileEntry>, destinationDirectory: LocalFs) {
        copyEntries(sourceDirectory, entries, destinationDirectory)
        for (entry in entries) {
            try {
                sourceDirectory.deleteEntry(entry.name, recursive = true)
            } catch (e: Exception) {
                throw IOException(
                    "Copied \"${entry.name}\" but could not remove the source item: ${e.message}",
                    e
                )
            }
        }
    }

    private fun copyItem(
        sourceDirectory: LocalFs,
        name: String,
        isDirectory: Boolean,
        destinationDirectory: LocalFs,
        depth: Int
    ) {
        if (depth > MAX_DEPTH) {
            throw IOException("Local folders are nested too deeply to copy: $name")
        }
        if (isDirectory) {
            destinationDirectory.createDirectory(name)
            val sourceChild = sourceDirectory.childDirectory(name)
            val destinationChild = destinationDirectory.childDirectory(name)
            for (child in sourceChild.listEntries()) {
                copyItem(
                    sourceDirectory = sourceChild,
                    name = child.name,
                    isDirectory = child.isDirectory,
                    destinationDirectory = destinationChild,
                    depth = depth + 1
                )
            }
        } else {
            copyFile(sourceDirectory, name, destinationDirectory, name)
        }
    }

    private fun copyFile(
        sourceDirectory: LocalFs,
        sourceName: String,
        destinationDirectory: LocalFs,
        destinationName: String
    ) {
        val input = sourceDirectory.openInput(sourceName)
        val output = destinationDirectory.openWrite(destinationName)
        try {
            input.use { source ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read > 0) output.output.write(buffer, 0, read)
                }
            }
            output.commit()
        } catch (e: Exception) {
            runCatching { output.abort() }
            throw if (e is IOException) e else IOException(
                "Could not copy \"$sourceName\": ${e.message}",
                e
            )
        }
    }
}
