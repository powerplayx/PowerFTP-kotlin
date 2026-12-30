package com.powerftp.kotlin.core

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A stable GitHub release that contains an installable PowerFTP Kotlin APK. */
data class UpdateRelease(
    val tagName: String,
    val version: String,
    val releaseName: String,
    val releaseUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    val checksumUrl: String?,
    val notes: String
)

/**
 * Dependency-free GitHub release lookup and APK download support. Network calls are
 * synchronous and intended to be run off the main thread; the parsing helpers are pure so
 * they can be covered by host-side JVM tests.
 */
object UpdateChecker {
    const val REPOSITORY = "powerplayx/PowerFTP-kotlin"
    const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/$REPOSITORY/releases/latest"
    const val WEB_LATEST_RELEASE_URL =
        "https://github.com/$REPOSITORY/releases/latest"
    const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private const val USER_AGENT = "PowerFTP-Kotlin-Updater"
    private const val MAX_REDIRECTS = 5

    fun versionFromTag(tag: String): String? =
        Regex("""(?i)(\d+(?:\.\d+)+)""").find(tag.trim())?.groupValues?.get(1)

    fun compareVersions(a: String, b: String): Int {
        val left = versionParts(a)
        val right = versionParts(b)
        val length = maxOf(left.size, right.size)
        for (index in 0 until length) {
            val difference = left.getOrElse(index) { 0 }.compareTo(right.getOrElse(index) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }

    fun isNewer(latest: String, current: String): Boolean = compareVersions(latest, current) > 0

    private fun versionParts(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V").split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }.ifEmpty { listOf(0) }

    /** Selects the non-debug release APK and its checksum asset from the GitHub API reply. */
    fun parseLatestRelease(jsonText: String): UpdateRelease {
        val root = try {
            Json.parse(jsonText).asJsonObject()
        } catch (error: Exception) {
            throw IOException("GitHub returned an invalid release response: ${error.message}", error)
        } ?: throw IOException("GitHub returned an unexpected release response.")
        if (root.jsonBool("draft", false) || root.jsonBool("prerelease", false)) {
            throw IOException("The latest GitHub release is not a published stable release.")
        }
        val tagName = root.jsonString("tag_name").trim()
        if (tagName.isBlank()) throw IOException("The latest GitHub release has no tag.")
        val assets = (root["assets"] as? List<*>)
            ?.mapNotNull { it.asJsonObject() }
            .orEmpty()
        val version = versionFromTag(tagName)
            ?: assets.mapNotNull { asset ->
                Regex("""(?i)PowerFTP-kotlin-(\d+(?:\.\d+)+)\.apk""")
                    .find(asset.jsonString("name"))
                    ?.groupValues?.get(1)
            }.firstOrNull()
            ?: tagName.trimStart('v', 'V')
        val apkAsset = assets
            .filter { asset ->
                val name = asset.jsonString("name")
                name.endsWith(".apk", ignoreCase = true) &&
                    !name.contains("debug", ignoreCase = true)
            }
            .sortedByDescending { asset ->
                val name = asset.jsonString("name")
                if (name.equals("PowerFTP-kotlin-$version.apk", ignoreCase = true)) 1 else 0
            }
            .firstOrNull()
            ?: throw IOException("The latest GitHub release does not contain a release APK.")
        val apkName = apkAsset.jsonString("name")
        val apkUrl = apkAsset.jsonString("browser_download_url")
        if (apkUrl.isBlank()) throw IOException("The update APK has no download URL.")
        val checksumUrl = assets
            .firstOrNull { asset ->
                asset.jsonString("name").equals("$apkName.sha256", ignoreCase = true)
            }
            ?.jsonString("browser_download_url")
            ?.takeIf { it.isNotBlank() }
        return UpdateRelease(
            tagName = tagName,
            version = version,
            releaseName = root.jsonString("name").ifBlank { tagName },
            releaseUrl = root.jsonString("html_url"),
            apkName = apkName,
            apkUrl = apkUrl,
            apkSize = apkAsset.jsonLong("size", 0),
            checksumUrl = checksumUrl,
            notes = root.jsonString("body")
        )
    }

    fun fetchLatestRelease(
        apiUrl: String = LATEST_RELEASE_URL,
        webUrl: String = WEB_LATEST_RELEASE_URL,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000
    ): UpdateRelease {
        return try {
            fetchLatestReleaseFromApi(apiUrl, connectTimeoutMs, readTimeoutMs)
        } catch (error: GitHubHttpException) {
            if (error.statusCode == 403 || error.statusCode == 429 || error.statusCode >= 500) {
                fetchLatestReleaseFromWeb(webUrl, connectTimeoutMs, readTimeoutMs)
            } else {
                throw error
            }
        }
    }

    private fun fetchLatestReleaseFromApi(
        apiUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): UpdateRelease {
        val connection = openFollowingRedirects(
            apiUrl,
            accept = "application/vnd.github+json",
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )
        val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        connection.disconnect()
        return parseLatestRelease(text)
    }

    /**
     * Fallback for GitHub API rate limits. The public releases/latest URL redirects to the
     * release tag page, which gives us the tag without using the rate-limited API. Release
     * asset names follow the build script's PowerFTP-kotlin-<version>.apk convention.
     */
    fun fetchLatestReleaseFromWeb(
        webUrl: String = WEB_LATEST_RELEASE_URL,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000
    ): UpdateRelease {
        val connection = openFollowingRedirects(
            webUrl,
            accept = "text/html",
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )
        val finalUrl = connection.url.toString()
        connection.disconnect()
        val encodedTag = Regex("""/releases/tag/([^/?#]+)""")
            .find(finalUrl)
            ?.groupValues
            ?.get(1)
            ?: throw IOException("Could not determine the latest GitHub release tag.")
        val tagName = java.net.URLDecoder.decode(encodedTag, "UTF-8")
        val version = versionFromTag(tagName)
            ?: throw IOException("The latest GitHub release tag is not a version: $tagName")
        val apkName = "PowerFTP-kotlin-$version.apk"
        val apkUrl =
            "https://github.com/$REPOSITORY/releases/download/$tagName/$apkName"
        return UpdateRelease(
            tagName = tagName,
            version = version,
            releaseName = "PowerFTP Kotlin $version",
            releaseUrl = finalUrl,
            apkName = apkName,
            apkUrl = apkUrl,
            apkSize = 0L,
            checksumUrl = "$apkUrl.sha256",
            notes = ""
        )
    }

    fun parseSha256(text: String): String? =
        Regex("""[0-9a-fA-F]{64}""").find(text)?.value?.lowercase()

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Fetches the release checksum, downloads the APK to [target], and verifies its SHA-256. */
    fun downloadReleaseApk(
        release: UpdateRelease,
        target: File,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 60_000,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) {
        val checksumUrl = release.checksumUrl
            ?: throw IOException("This release does not include a SHA-256 checksum.")
        val checksumConnection = openFollowingRedirects(
            checksumUrl,
            accept = "text/plain",
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )
        val checksumText = checksumConnection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        checksumConnection.disconnect()
        val expected = parseSha256(checksumText)
            ?: throw IOException("The release SHA-256 checksum file is invalid.")
        downloadApk(
            url = release.apkUrl,
            target = target,
            expectedSha256 = expected,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            onProgress = onProgress
        )
    }

    fun downloadApk(
        url: String,
        target: File,
        expectedSha256: String?,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 60_000,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) {
        val connection = openFollowingRedirects(
            url,
            accept = "application/octet-stream",
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )
        val total = connection.contentLengthLong.takeIf { it > 0L } ?: 0L
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".download")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }
        } catch (error: Exception) {
            temp.delete()
            throw error
        } finally {
            connection.disconnect()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (expectedSha256 != null && !actual.equals(expectedSha256, ignoreCase = true)) {
            temp.delete()
            throw IOException("Downloaded update failed SHA-256 verification.")
        }
        if (target.exists() && !target.delete()) {
            temp.delete()
            throw IOException("Could not replace the previous update download.")
        }
        if (!temp.renameTo(target)) {
            try {
                temp.copyTo(target, overwrite = true)
            } finally {
                temp.delete()
            }
        }
    }

    private fun openFollowingRedirects(
        url: String,
        accept: String?,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection {
        var current = URL(url)
        var redirects = 0
        while (true) {
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (accept != null) connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            val code = connection.responseCode
            if (code in 300..399 && code != 304) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                    throw IOException("GitHub returned an invalid redirect (HTTP $code).")
                }
                current = URL(current, location)
                redirects++
                continue
            }
            if (code !in 200..299) {
                val message = connection.errorStream
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                    .replace(Regex("""\s+"""), " ")
                    .take(240)
                connection.disconnect()
                throw GitHubHttpException(
                    code,
                    if (message.isNotBlank()) "GitHub returned HTTP $code: $message"
                    else "GitHub returned HTTP $code."
                )
            }
            return connection
        }
    }
}

class GitHubHttpException(
    val statusCode: Int,
    message: String
) : IOException(message)
