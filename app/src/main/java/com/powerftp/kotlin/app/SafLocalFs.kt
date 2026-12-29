package com.powerftp.kotlin.app

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.powerftp.kotlin.core.FileEntry
import com.powerftp.kotlin.core.FtpPaths
import com.powerftp.kotlin.core.LocalFs
import com.powerftp.kotlin.core.LocalLocation
import com.powerftp.kotlin.core.LocalWriteHandle
import com.powerftp.kotlin.core.SafNode
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * A local folder mounted through the Storage Access Framework. All navigation happens
 * inside one persisted document tree; the current chain of document IDs and names is
 * kept in the location so Up and breadcrumbs work without provider-specific queries.
 */
class SafLocalFs(
    private val context: Context,
    override val location: LocalLocation.SafDir
) : LocalFs {
    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val treeUri: Uri = Uri.parse(location.treeUri)
    private val currentDocId: String = location.chain.last().docId
    private val childrenUri: Uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
    private val currentUri: Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDocId)

    private data class Child(
        val docId: String,
        val name: String,
        val mime: String,
        val size: Long,
        val modified: Long
    ) {
        val isDirectory: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    }

    override val displayPath: String
        get() {
            val names = ArrayList<String>()
            names.add(location.treeLabel)
            for (node in location.chain.drop(1)) names.add(node.name)
            return names.joinToString("/")
        }

    override val fileDirectory: java.io.File? = null

    override fun listEntries(): List<FileEntry> {
        val rows = queryChildren(currentDocId)
        return rows.map {
            FileEntry(
                it.name,
                it.isDirectory,
                if (it.isDirectory) 0L else it.size,
                it.modified,
                isHidden = it.name.startsWith(".")
            )
        }
    }

    override fun statEntry(name: String): FileEntry? {
        val child = findChild(name) ?: return null
        return FileEntry(
            child.name,
            child.isDirectory,
            if (child.isDirectory) 0L else child.size,
            child.modified,
            isHidden = child.name.startsWith(".")
        )
    }

    override fun openInput(name: String): InputStream {
        val child = findChild(name) ?: throw IOException("The local item does not exist: $name")
        if (child.isDirectory) throw IOException("The selected item is not a file: $name")
        return resolver.openInputStream(documentUri(child.docId))
            ?: throw IOException("Could not open the local file: $name")
    }

    override fun openWrite(name: String): LocalWriteHandle {
        requireName(name)
        val existing = findChild(name)
        if (existing != null && existing.isDirectory) {
            throw IOException("A local folder with the same name already exists: $name")
        }
        val tempName = ".powerftp-${UUID.randomUUID()}.part"
        val tempUri: Uri? = try {
            DocumentsContract.createDocument(
                resolver, childrenUri, "application/octet-stream", tempName
            )
        } catch (_: Exception) {
            null
        }
        val useTemp = tempUri != null
        val targetUri: Uri? = if (useTemp) {
            tempUri
        } else {
            existing?.let { documentUri(it.docId) }
                ?: try {
                    DocumentsContract.createDocument(resolver, childrenUri, "application/octet-stream", name)
                } catch (_: Exception) {
                    null
                }
        }
        if (targetUri == null) throw IOException("Could not create the local file: $name")
        val output: OutputStream = try {
            resolver.openOutputStream(targetUri, "wt")
                ?: resolver.openOutputStream(targetUri, "w")
                ?: throw IOException("Could not open the local file for writing: $name")
        } catch (e: Exception) {
            if (useTemp) try { DocumentsContract.deleteDocument(resolver, targetUri) } catch (_: Exception) {}
            throw if (e is IOException) e else IOException("Could not open the local file for writing: $name", e)
        }
        return object : LocalWriteHandle {
            private var finished = false
            override val output: OutputStream = output

            override fun commit() {
                if (finished) return
                finished = true
                try {
                    output.flush()
                    output.close()
                    if (useTemp) {
                        val oldTarget = findChild(name)
                        if (oldTarget != null) {
                            try { DocumentsContract.deleteDocument(resolver, documentUri(oldTarget.docId)) } catch (_: Exception) {}
                        }
                        val renamed = try {
                            DocumentsContract.renameDocument(resolver, targetUri, name)
                        } catch (_: Exception) {
                            null
                        }
                        if (renamed == null) {
                            try { DocumentsContract.deleteDocument(resolver, targetUri) } catch (_: Exception) {}
                            throw IOException("Could not finalize the downloaded file: $name")
                        }
                    }
                } catch (e: Exception) {
                    throw if (e is IOException) e else IOException(e.message, e)
                }
            }

            override fun abort() {
                if (finished) return
                finished = true
                try { output.close() } catch (_: Exception) {}
                if (useTemp) {
                    try { DocumentsContract.deleteDocument(resolver, targetUri) } catch (_: Exception) {}
                } else if (existing == null) {
                    try { DocumentsContract.deleteDocument(resolver, targetUri) } catch (_: Exception) {}
                }
            }
        }
    }

    override fun createDirectory(name: String) {
        requireName(name)
        if (findChild(name) != null) throw IOException("An item named \"$name\" already exists.")
        val created = try {
            DocumentsContract.createDocument(resolver, childrenUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
        } catch (e: Exception) {
            throw IOException("Could not create the folder \"$name\": ${e.message}", e)
        }
        if (created == null) throw IOException("Could not create the folder \"$name\".")
    }

    override fun deleteEntry(name: String, recursive: Boolean) {
        requireName(name)
        val child = findChild(name) ?: throw IOException("The local item does not exist: $name")
        if (child.isDirectory) {
            if (!recursive) {
                if (queryChildren(child.docId).isNotEmpty()) throw IOException("The folder is not empty: $name")
            } else {
                deleteChildrenRecursively(child.docId)
            }
        }
        val deleted = try {
            DocumentsContract.deleteDocument(resolver, documentUri(child.docId))
        } catch (e: Exception) {
            throw IOException("Could not delete \"$name\": ${e.message}", e)
        }
        if (!deleted) throw IOException("Could not delete \"$name\".")
    }

    private fun deleteChildrenRecursively(parentDocId: String) {
        for (child in queryChildren(parentDocId)) {
            if (child.isDirectory) deleteChildrenRecursively(child.docId)
            try {
                DocumentsContract.deleteDocument(resolver, documentUri(child.docId))
            } catch (e: Exception) {
                throw IOException("Could not delete \"${child.name}\": ${e.message}", e)
            }
        }
    }

    override fun renameEntry(oldName: String, newName: String) {
        requireName(oldName)
        requireName(newName)
        val source = findChild(oldName) ?: throw IOException("The local item does not exist: $oldName")
        if (findChild(newName) != null) throw IOException("An item named \"$newName\" already exists.")
        val renamed = try {
            DocumentsContract.renameDocument(resolver, documentUri(source.docId), newName)
        } catch (e: Exception) {
            throw IOException("Could not rename \"$oldName\" to \"$newName\": ${e.message}", e)
        }
        if (renamed == null) throw IOException("Could not rename \"$oldName\" to \"$newName\".")
    }

    override fun childDirectory(name: String): LocalFs {
        requireName(name)
        val child = findChild(name) ?: throw IOException("The local folder does not exist: $name")
        if (!child.isDirectory) throw IOException("The local item is not a folder: $name")
        return SafLocalFs(
            context = context,
            location = location.copy(chain = location.chain + SafNode(child.docId, child.name))
        )
    }

    override fun parentDirectory(): LocalFs? {
        if (location.chain.size <= 1) return null
        return SafLocalFs(
            context = context,
            location = location.copy(chain = location.chain.dropLast(1))
        )
    }

    /** The content URI of a direct child, used to hand files to other apps. */
    fun contentUriFor(name: String): Uri? = findChild(name)?.let { documentUri(it.docId) }

    fun mimeTypeFor(name: String): String? = findChild(name)?.mime

    private fun findChild(name: String): Child? = queryChildren(currentDocId).firstOrNull { it.name == name }

    private fun queryChildren(parentDocId: String): List<Child> {
        val uri = if (parentDocId == currentDocId) {
            childrenUri
        } else {
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        }
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val result = ArrayList<Child>()
        val cursor = try {
            resolver.query(uri, projection, null, null, null)
        } catch (e: Exception) {
            throw IOException("Cannot read the mounted folder: ${e.message}", e)
        } ?: throw IOException("Cannot read the mounted folder.")
        cursor.use {
            val idIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (it.moveToNext()) {
                if (idIndex < 0 || nameIndex < 0) continue
                val id = it.getString(idIndex) ?: continue
                val name = it.getString(nameIndex) ?: continue
                if (name == "." || name == "..") continue
                val mime = if (mimeIndex >= 0) it.getString(mimeIndex) ?: "application/octet-stream" else "application/octet-stream"
                val size = if (sizeIndex >= 0 && !it.isNull(sizeIndex)) {
                    try { it.getLong(sizeIndex) } catch (_: Exception) { 0L }
                } else 0L
                val modified = if (modifiedIndex >= 0 && !it.isNull(modifiedIndex)) {
                    try { it.getLong(modifiedIndex) } catch (_: Exception) { 0L }
                } else 0L
                result.add(Child(id, name, mime, size.coerceAtLeast(0), modified.coerceAtLeast(0)))
            }
        }
        return result
    }

    private fun documentUri(docId: String): Uri =
        if (docId == currentDocId) currentUri else DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)

    private fun requireName(name: String) {
        if (!FtpPaths.isValidRemoteName(name)) throw IOException("The item name is not valid.")
    }
}
