package com.powerftp.kotlin.core

/**
 * Recursive totals for one local or remote item. Folder counts exclude the
 * selected folder itself; file entries report one file and no folders.
 */
data class PropertyScanResult(
    val files: Long,
    val folders: Long,
    val bytes: Long,
    val error: String? = null
)
