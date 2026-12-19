package com.powerftp.kotlin.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Base64
import com.powerftp.kotlin.core.FileLocalFs
import com.powerftp.kotlin.core.Json
import com.powerftp.kotlin.core.LocalFs
import com.powerftp.kotlin.core.LocalLocation
import com.powerftp.kotlin.core.MountedPlace
import com.powerftp.kotlin.core.SafNode
import com.powerftp.kotlin.core.asJsonObject
import com.powerftp.kotlin.core.jsonString
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Creates local-folder objects for filesystem folders and mounted document trees.
 * Without broad storage access, file paths are confined to PowerFTP's own storage folder;
 * when the user grants All files access, internal shared storage becomes browsable as a
 * filesystem root as well. Other device folders remain reachable through SAF.
 */
class LocalFsProvider(private val context: Context) {
    private val appContext: Context = context.applicationContext
    private val resolver = appContext.contentResolver

    val appRoot: File = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "PowerFTP").let {
        it.mkdirs()
        it.canonicalFile
    }

    fun defaultLocation(): LocalLocation.FileDir = LocalLocation.FileDir(appRoot.path)

    /**
     * Internal shared storage when the app holds All files access (or the legacy storage
     * permissions on older Android versions); otherwise null.
     */
    fun deviceStorageLocation(): LocalLocation.FileDir? {
        val root = sharedStorageRoot() ?: return null
        return LocalLocation.FileDir(root.path)
    }

    fun openDeviceStorage(): LocalFs? = openOrNull(deviceStorageLocation())

    /** Display path for the Device storage entry, available even before permission is granted. */
    fun deviceStoragePath(): String {
        return try {
            Environment.getExternalStorageDirectory()?.absolutePath ?: "/storage/emulated/0"
        } catch (_: Exception) {
            "/storage/emulated/0"
        }
    }

    fun open(location: LocalLocation): LocalFs? {
        return try {
            when (location) {
                is LocalLocation.FileDir -> {
                    val requested = File(location.path).canonicalFile
                    val sharedRoot = sharedStorageRoot()
                    val root = if (sharedRoot != null && isInside(requested, sharedRoot)) {
                        sharedRoot
                    } else {
                        appRoot
                    }
                    FileLocalFs(requested, root)
                }
                is LocalLocation.SafDir -> {
                    if (!hasPersistedAccess(location.treeUri)) null
                    else SafLocalFs(appContext, location)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun openOrNull(location: LocalLocation?): LocalFs? {
        if (location == null) return null
        return open(location)
    }

    private fun sharedStorageRoot(): File? {
        if (!hasBroadStorageAccess(appContext)) return null
        return try {
            val root = Environment.getExternalStorageDirectory()?.canonicalFile ?: return null
            if (root.isDirectory) root else null
        } catch (_: Exception) {
            null
        }
    }

    private fun isInside(file: File, root: File): Boolean {
        return file.path == root.path || file.path.startsWith(root.path + File.separator)
    }

    fun mountedRoot(place: MountedPlace): LocalLocation.SafDir {
        val treeUri = Uri.parse(place.treeUri)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = queryTreeLabel(treeUri) ?: place.name
        return LocalLocation.SafDir(
            treeUri = place.treeUri,
            treeLabel = rootName,
            chain = listOf(SafNode(rootDocId, rootName))
        )
    }

    fun encode(location: LocalLocation): String {
        return when (location) {
            is LocalLocation.FileDir -> location.path
            is LocalLocation.SafDir -> {
                val root = LinkedHashMap<String, Any?>()
                root["tree"] = location.treeUri
                root["label"] = location.treeLabel
                root["nodes"] = location.chain.map {
                    linkedMapOf<String, Any?>("id" to it.docId, "name" to it.name)
                }
                val encoded = Base64.encodeToString(
                    Json.stringify(root, false).toByteArray(StandardCharsets.UTF_8),
                    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                )
                SAF_PREFIX + encoded
            }
        }
    }

    fun decode(encoded: String?): LocalLocation? {
        if (encoded.isNullOrBlank()) return null
        if (!encoded.startsWith(SAF_PREFIX)) {
            return if (encoded.startsWith("/") || encoded.matches(Regex("^[A-Za-z]:[\\\\/].*"))) {
                LocalLocation.FileDir(encoded)
            } else null
        }
        return try {
            val bytes = Base64.decode(
                encoded.removePrefix(SAF_PREFIX),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val root = Json.parse(String(bytes, StandardCharsets.UTF_8)).asJsonObject() ?: return null
            val tree = root.jsonString("tree")
            if (tree.isBlank()) return null
            val label = root.jsonString("label").ifBlank { "Folder" }
            val nodes = (root["nodes"] as? List<*>)?.mapNotNull { item ->
                val row = item.asJsonObject() ?: return@mapNotNull null
                val id = row.jsonString("id")
                if (id.isBlank()) null else SafNode(id, row.jsonString("name").ifBlank { label })
            } ?: emptyList()
            if (nodes.isEmpty()) return null
            LocalLocation.SafDir(tree, label, nodes)
        } catch (_: Exception) {
            null
        }
    }

    fun hasPersistedAccess(treeUri: String): Boolean {
        return try {
            val uri = Uri.parse(treeUri)
            resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Persists read/write access for a folder chosen with ACTION_OPEN_DOCUMENT_TREE and
     * returns a mount entry, or null when the provider does not offer persistable access.
     */
    fun addMountedTree(uri: Uri): MountedPlace? {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        var granted = false
        try {
            resolver.takePersistableUriPermission(uri, read or write)
            granted = true
        } catch (_: Exception) {
            try {
                resolver.takePersistableUriPermission(uri, read)
                granted = true
            } catch (_: Exception) {
                granted = false
            }
        }
        if (!granted || !hasPersistedAccess(uri.toString())) return null
        val label = queryTreeLabel(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Folder"
        return MountedPlace(label.ifBlank { "Folder" }, uri.toString())
    }

    fun releaseMounted(place: MountedPlace) {
        try {
            val uri = Uri.parse(place.treeUri)
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.releasePersistableUriPermission(uri, flags)
        } catch (_: Exception) {
        }
    }

    private fun queryTreeLabel(treeUri: Uri): String? {
        return try {
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            resolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val SAF_PREFIX = "pfmsaf:"
    }
}
