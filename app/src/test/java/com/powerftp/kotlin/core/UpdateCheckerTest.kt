package com.powerftp.kotlin.core

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateCheckerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun parsesLatestReleaseAndSelectsReleaseApk() {
        val json = """
            {
              "tag_name": "v1.32",
              "name": "PowerFTP Kotlin 1.32",
              "html_url": "https://github.com/powerplayx/PowerFTP-kotlin/releases/tag/v1.32",
              "body": "Release notes",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "PowerFTP-kotlin-1.32-debug.apk",
                  "browser_download_url": "https://example.test/debug.apk",
                  "size": 100
                },
                {
                  "name": "PowerFTP-kotlin-1.32.apk.sha256",
                  "browser_download_url": "https://example.test/release.apk.sha256",
                  "size": 90
                },
                {
                  "name": "PowerFTP-kotlin-1.32.apk",
                  "browser_download_url": "https://example.test/release.apk",
                  "size": 200
                }
              ]
            }
        """.trimIndent()
        val release = UpdateChecker.parseLatestRelease(json)
        assertEquals("v1.32", release.tagName)
        assertEquals("1.32", release.version)
        assertEquals("PowerFTP Kotlin 1.32", release.releaseName)
        assertEquals("PowerFTP-kotlin-1.32.apk", release.apkName)
        assertEquals("https://example.test/release.apk", release.apkUrl)
        assertEquals(200L, release.apkSize)
        assertEquals("https://example.test/release.apk.sha256", release.checksumUrl)
        assertEquals("Release notes", release.notes)
    }

    @Test
    fun comparesVersionsNumerically() {
        assertTrue(UpdateChecker.isNewer("1.32", "1.31"))
        assertFalse(UpdateChecker.isNewer("1.9", "1.31"))
        assertTrue(UpdateChecker.isNewer("1.31.1", "1.31"))
        assertTrue(UpdateChecker.isNewer("2.0", "1.99"))
        assertFalse(UpdateChecker.isNewer("1.31", "1.31"))
        assertFalse(UpdateChecker.isNewer("1.30", "1.31"))
        assertEquals(0, UpdateChecker.compareVersions("1.31", "1.31.0"))
        assertEquals(0, UpdateChecker.compareVersions("v1.31", "1.31"))
        assertEquals(0, UpdateChecker.compareVersions("1.31-beta", "1.31"))
        assertEquals("1.32", UpdateChecker.versionFromTag("v1.32"))
        assertEquals("2.5", UpdateChecker.versionFromTag("release-2.5"))
        assertNull(UpdateChecker.versionFromTag("nightly"))
    }

    @Test
    fun parsesChecksumText() {
        val hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        assertEquals(hash, UpdateChecker.parseSha256("$hash  PowerFTP-kotlin-1.32.apk\n"))
        assertEquals(hash, UpdateChecker.parseSha256(hash.uppercase()))
        assertNull(UpdateChecker.parseSha256("not a checksum"))
    }

    @Test
    fun fetchesReleaseAndDownloadsVerifiedApkThroughRedirect() {
        val apkBytes = ByteArray(160_000) { index -> (index % 251).toByte() }
        val hash = MessageDigest.getInstance("SHA-256").digest(apkBytes)
            .joinToString("") { "%02x".format(it) }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val releaseJson = """
            {
              "tag_name": "v1.32",
              "name": "PowerFTP Kotlin 1.32",
              "html_url": "https://github.com/powerplayx/PowerFTP-kotlin/releases/tag/v1.32",
              "body": "Release notes",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "PowerFTP-kotlin-1.32.apk",
                  "browser_download_url": "http://127.0.0.1:$port/asset.apk",
                  "size": ${apkBytes.size}
                },
                {
                  "name": "PowerFTP-kotlin-1.32.apk.sha256",
                  "browser_download_url": "http://127.0.0.1:$port/checksum.txt",
                  "size": 92
                }
              ]
            }
        """.trimIndent()
        server.createContext("/latest") { exchange ->
            val body = releaseJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/asset.apk") { exchange ->
            exchange.responseHeaders.add("Location", "/cdn.apk")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/cdn.apk") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
            exchange.sendResponseHeaders(200, apkBytes.size.toLong())
            exchange.responseBody.use { it.write(apkBytes) }
        }
        server.createContext("/checksum.txt") { exchange ->
            val body = "$hash  PowerFTP-kotlin-1.32.apk\n".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/bad-checksum.txt") { exchange ->
            val body = ("0".repeat(64) + "  PowerFTP-kotlin-1.32.apk\n").toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/api-403") { exchange ->
            val body = """{"message":"API rate limit exceeded"}""".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(403, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/web") { exchange ->
            exchange.responseHeaders.add("Location", "/releases/tag/v1.32")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/releases/tag/v1.32") { exchange ->
            val body = "<html>release</html>".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val release = UpdateChecker.fetchLatestRelease("http://127.0.0.1:$port/latest")
            assertEquals("1.32", release.version)
            assertEquals(apkBytes.size.toLong(), release.apkSize)
            val target = File(temporaryFolder.root, "PowerFTP-kotlin-1.32.apk")
            var lastDone = 0L
            var lastTotal = 0L
            UpdateChecker.downloadReleaseApk(release, target) { done, total ->
                lastDone = done
                lastTotal = total
            }
            assertArrayEquals(apkBytes, target.readBytes())
            assertEquals(hash, UpdateChecker.sha256Hex(target))
            assertEquals(apkBytes.size.toLong(), lastDone)
            assertEquals(apkBytes.size.toLong(), lastTotal)

            val badRelease = release.copy(
                checksumUrl = "http://127.0.0.1:$port/bad-checksum.txt"
            )
            val badTarget = File(temporaryFolder.root, "bad.apk")
            assertThrows(IOException::class.java) {
                UpdateChecker.downloadReleaseApk(badRelease, badTarget)
            }
            assertFalse(badTarget.exists())
            assertFalse(File(temporaryFolder.root, "bad.apk.download").exists())
            val missingChecksum = release.copy(checksumUrl = null)
            assertThrows(IOException::class.java) {
                UpdateChecker.downloadReleaseApk(missingChecksum, badTarget)
            }

            val fallback = UpdateChecker.fetchLatestRelease(
                apiUrl = "http://127.0.0.1:$port/api-403",
                webUrl = "http://127.0.0.1:$port/web"
            )
            assertEquals("v1.32", fallback.tagName)
            assertEquals("1.32", fallback.version)
            assertEquals("PowerFTP-kotlin-1.32.apk", fallback.apkName)
            assertEquals(
                "https://github.com/powerplayx/PowerFTP-kotlin/releases/download/v1.32/PowerFTP-kotlin-1.32.apk",
                fallback.apkUrl
            )
            assertEquals(
                "https://github.com/powerplayx/PowerFTP-kotlin/releases/download/v1.32/PowerFTP-kotlin-1.32.apk.sha256",
                fallback.checksumUrl
            )
        } finally {
            server.stop(0)
        }
    }
}
