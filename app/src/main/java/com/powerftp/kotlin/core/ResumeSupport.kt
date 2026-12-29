package com.powerftp.kotlin.core

import java.util.Locale

const val DOWNLOAD_PART_SUFFIX = ".pftmp"

/**
 * Hidden, fingerprinted name used for an in-progress upload. The size and modification
 * time make a retry pick up the same part without attaching data from a changed source
 * file. The leading dot keeps the part out of normal listings.
 */
fun uploadPartPath(remoteFilePath: String, sourceSize: Long, sourceModified: Long): String {
    val normalized = FtpPaths.normalizeRemoteFile(remoteFilePath)
    val slash = normalized.lastIndexOf('/')
    val directory = normalized.substring(0, slash + 1)
    val destinationName = normalized.substring(slash + 1).ifEmpty { "upload" }
    val sizeHex = String.format(Locale.US, "%016x", sourceSize.coerceAtLeast(0L))
    val modifiedHex = String.format(Locale.US, "%016x", sourceModified.coerceAtLeast(0L))
    val partName = ".$destinationName.powerftp-$sizeHex-$modifiedHex.part"
    return directory + partName
}

private val uploadPartNamePattern =
    Regex("""^\.(.+)\.powerftp-[0-9a-fA-F]{16}-[0-9a-fA-F]{16}\.part$""")

/** The destination file name represented by a resumable upload part, when it is one. */
fun uploadPartOriginalName(name: String): String? =
    uploadPartNamePattern.matchEntire(name)?.groupValues?.getOrNull(1)

/** True for local download and upload staging names that a folder comparison must ignore. */
fun isCompareTempName(name: String): Boolean {
    if (name.endsWith(DOWNLOAD_PART_SUFFIX, ignoreCase = true) &&
        name.length >= DOWNLOAD_PART_SUFFIX.length
    ) return true
    return name.length >= 8 &&
        name.startsWith(".") &&
        name.contains(".powerftp-") &&
        name.endsWith(".part", ignoreCase = true)
}
