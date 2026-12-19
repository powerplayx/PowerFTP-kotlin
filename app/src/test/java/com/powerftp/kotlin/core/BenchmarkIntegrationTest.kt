package com.powerftp.kotlin.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in end-to-end test of the benchmark engine against a real FTP server. It is
 * skipped unless POWERFTP_BENCHMARK_HOST and POWERFTP_BENCHMARK_SOURCE are set. The
 * remote source folder is only read; the test writes and then removes its own
 * /Downloads/up-benchmark-smoke folder.
 */
class BenchmarkIntegrationTest {
    @Test
    fun runsAllSixStepsAndCleansUp() {
        val host = System.getenv("POWERFTP_BENCHMARK_HOST")
        val source = System.getenv("POWERFTP_BENCHMARK_SOURCE")
        val remoteFolder = System.getenv("POWERFTP_BENCHMARK_REMOTE_FOLDER") ?: "up-benchmark-smoke"
        assumeTrue("Set POWERFTP_BENCHMARK_HOST to run this test", !host.isNullOrBlank())
        assumeTrue("Set POWERFTP_BENCHMARK_SOURCE to run this test", !source.isNullOrBlank())
        val localRoot = Files.createTempDirectory("powerftp-benchmark-test").toFile()
        try {
            val config = BenchmarkConfig(
                host = host!!,
                port = System.getenv("POWERFTP_BENCHMARK_PORT")?.toIntOrNull() ?: 21,
                username = System.getenv("POWERFTP_BENCHMARK_USER") ?: "deck",
                password = System.getenv("POWERFTP_BENCHMARK_PASSWORD") ?: "0000",
                remoteSourceDirectory = source!!,
                localRoot = localRoot.absolutePath,
                appName = "PowerFTP kolin",
                remoteUploadsParent = "/Downloads",
                remoteBenchmarkFolder = remoteFolder,
                permissionMode = "0755",
                recursivePermissions = false,
                resultDirectory = File(localRoot, "results").absolutePath
            )
            val report = runBenchmark(
                config,
                BenchmarkEnvironment(appVersion = "test", androidVersion = "JVM", sdkInt = 0, manufacturer = "test", deviceModel = "test")
            )
            assertTrue(report.error, report.success)
            assertEquals(BENCHMARK_STEP_NAMES.size, report.steps.size)
            assertEquals((1..BENCHMARK_STEP_NAMES.size).toList(), report.steps.map { it.number })
            assertTrue(report.steps.all { it.status == BenchmarkStep.STATUS_OK })
            assertTrue("Downloaded file count should be positive", report.totals.files > 0)
            assertTrue("Downloaded byte count should be positive", report.totals.downloadBytes > 0)
            assertEquals(report.totals.downloadBytes, report.totals.uploadBytes)
            assertFalse("Local app folder should be deleted", File(localRoot, config.appName).exists())
            assertFalse(report.toJson().contains("0000"))
            assertTrue(report.toJson().contains("\"permissionMode\": \"0755\""))

            val saved = saveBenchmarkReport(report, File(config.resultDirectory))
            assertTrue(saved.isFile)
            assertTrue(saved.readText().contains("\"schema\": \"powerftp-kotlin-benchmark-v1\""))

            val client = FtpClient(
                SiteProfile(
                    host = config.host,
                    port = config.port,
                    protocol = "ftp",
                    username = config.username,
                    password = config.password
                )
            )
            client.use {
                it.open()
                assertFalse(
                    "Remote benchmark folder should be deleted",
                    it.list(config.remoteParentPath).any { entry -> entry.name == config.remoteBenchmarkFolder }
                )
                assertTrue("Remote source folder should still exist", it.list(source).isNotEmpty())
            }
        } finally {
            localRoot.deleteRecursively()
        }
    }
}
