package com.powerftp.kotlin.core

import java.io.File
import java.nio.file.Files
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteStorageTest {
    private class FakeCipher : SecretCipher {
        override fun protect(plainText: String): String {
            if (plainText.isEmpty()) return ""
            return "enc:" + Base64.getEncoder().encodeToString(("powerftp:" + plainText).toByteArray())
        }

        override fun unprotect(protectedText: String): String {
            if (protectedText.isEmpty()) return ""
            require(protectedText.startsWith("enc:")) { "bad cipher text" }
            val decoded = String(Base64.getDecoder().decode(protectedText.removePrefix("enc:")))
            return decoded.removePrefix("powerftp:")
        }
    }

    private fun newDir(): File = Files.createTempDirectory("powerftp-storage-test").toFile()

    @Test
    fun savesAndLoadsSitesWithoutPlaintextPasswords() {
        val dir = newDir()
        val storage = SiteStorage(dir, FakeCipher())
        val site = SiteProfile(
            id = "id-1",
            name = "Test site",
            host = "ftp.example.com",
            port = 2121,
            protocol = "ftps",
            username = "alice",
            password = "s3cr3t-password",
            remotePath = "/public/",
            localPath = "/tmp/site",
            passiveMode = false,
            trustInvalidCertificate = true
        )
        storage.saveSites(listOf(site))
        val raw = storage.sitesFile.readText()
        assertFalse(raw.contains("s3cr3t-password"))
        assertTrue(raw.contains("PasswordProtected"))
        val loaded = storage.loadSites()
        assertEquals(1, loaded.size)
        val copy = loaded[0]
        assertEquals(site.id, copy.id)
        assertEquals(site.name, copy.name)
        assertEquals(site.host, copy.host)
        assertEquals(site.port, copy.port)
        assertEquals(site.protocol, copy.protocol)
        assertEquals(site.password, copy.password)
        assertEquals(site.remotePath, copy.remotePath)
        assertEquals(site.localPath, copy.localPath)
        assertEquals(site.passiveMode, copy.passiveMode)
        assertEquals(site.trustInvalidCertificate, copy.trustInvalidCertificate)
        assertEquals("", storage.lastError)
    }

    @Test
    fun savesAndLoadsSettingsAndDefaultsForLegacyFile() {
        val dir = newDir()
        val storage = SiteStorage(dir, FakeCipher())
        val settings = AppSettings(
            theme = "light",
            uiScalePercent = 90,
            lastSiteId = "abc",
            localPath = "/tmp/work",
            paneMode = PANE_MODE_LOCAL,
            showHiddenFiles = true,
            localColumnWidths = "140,68,74,50,50,70",
            remoteColumnWidths = "220,68,74,50,50,70",
            serveRoot = "/tmp/inbox",
            serveUsername = "receiver",
            servePassword = "server-secret",
            servePort = 2121,
            serveUseTls = false
        )
        settings.mountedPlaces.add(MountedPlace("Docs", "content://tree/docs"))
        storage.saveSettings(settings)
        val raw = storage.settingsFile.readText()
        assertFalse(raw.contains("server-secret"))
        assertTrue(raw.contains("\"PaneMode\": \"local\""))
        assertTrue(raw.contains("\"ShowRemotePane\": false"))
        val loaded = storage.loadSettings()
        assertEquals("light", loaded.theme)
        assertEquals(90, loaded.uiScalePercent)
        assertEquals("abc", loaded.lastSiteId)
        assertEquals("/tmp/work", loaded.localPath)
        assertEquals(PANE_MODE_LOCAL, loaded.paneMode)
        assertTrue(loaded.showHiddenFiles)
        assertEquals("140,68,74,50,50,70", loaded.localColumnWidths)
        assertEquals("220,68,74,50,50,70", loaded.remoteColumnWidths)
        assertEquals("/tmp/inbox", loaded.serveRoot)
        assertEquals("receiver", loaded.serveUsername)
        assertEquals("server-secret", loaded.servePassword)
        assertEquals(2121, loaded.servePort)
        assertFalse(loaded.serveUseTls)
        assertEquals(1, loaded.mountedPlaces.size)
        assertEquals("Docs", loaded.mountedPlaces[0].name)
        assertEquals("content://tree/docs", loaded.mountedPlaces[0].treeUri)
        assertEquals("", storage.lastError)

        // Settings files written by older versions omit most fields.
        storage.settingsFile.writeText(
            "{\"Theme\":\"dark\",\"LastSiteId\":\"\",\"LocalPath\":\"\",\"WindowWidth\":1400,\"WindowHeight\":840,\"Maximized\":false}"
        )
        val legacy = storage.loadSettings()
        assertEquals("dark", legacy.theme)
        assertEquals(DEFAULT_UI_SCALE_PERCENT, legacy.uiScalePercent)
        assertEquals(PANE_MODE_BOTH, legacy.paneMode)
        assertFalse(legacy.showHiddenFiles)
        assertEquals("", legacy.serveUsername)
        assertEquals(2121, legacy.servePort)
        assertTrue(legacy.serveUseTls)

        storage.settingsFile.writeText("{\"UiScalePercent\":42}")
        assertEquals(DEFAULT_UI_SCALE_PERCENT, storage.loadSettings().uiScalePercent)

        // Old ShowRemotePane values map to the new three-state pane mode.
        storage.settingsFile.writeText("{\"ShowRemotePane\":false}")
        assertEquals(PANE_MODE_LOCAL, storage.loadSettings().paneMode)
        storage.settingsFile.writeText("{\"ShowRemotePane\":true}")
        assertEquals(PANE_MODE_BOTH, storage.loadSettings().paneMode)
        storage.settingsFile.writeText("{\"PaneMode\":\"remote\",\"ShowRemotePane\":false}")
        assertEquals(PANE_MODE_REMOTE, storage.loadSettings().paneMode)
    }

    @Test
    fun themeDefaultsToUnsetAndBlueRoundTrips() {
        val storage = SiteStorage(newDir(), FakeCipher())
        assertEquals("", storage.loadSettings().theme)

        storage.saveSettings(AppSettings(theme = "blue"))
        assertEquals("blue", storage.loadSettings().theme)

        storage.saveSettings(AppSettings(theme = "not-a-theme"))
        assertEquals("", storage.loadSettings().theme)
    }

    @Test
    fun exportsWithoutAndWithPasswordsAndImportsFreshly() {
        val storage = SiteStorage(newDir(), FakeCipher())
        val sites = sampleSites()
        val without = storage.exportSitesJson(sites, false)
        assertTrue(without.contains("PowerFTP-sites"))
        assertFalse(without.contains("prod-secret"))
        assertFalse(without.contains("\"password\""))
        assertTrue(without.contains("prod.example.com"))
        val imported = storage.importSitesJson(without)
        assertEquals(0, imported.skipped)
        assertEquals(2, imported.sites.size)
        assertEquals("", imported.sites[0].password)
        assertEquals("Production", imported.sites[0].name)
        assertEquals("ftps", imported.sites[0].protocol)
        assertTrue(imported.sites[0].id != "a")

        val withPasswords = storage.exportSitesJson(sites, true)
        assertTrue(withPasswords.contains("\"includePasswords\": true"))
        val importedWithPasswords = storage.importSitesJson(withPasswords)
        assertEquals("prod-secret", importedWithPasswords.sites[0].password)
        assertEquals("test-secret", importedWithPasswords.sites[1].password)
        assertTrue(importedWithPasswords.sites[1].passiveMode)
        assertEquals(21, importedWithPasswords.sites[0].port)
    }

    @Test
    fun rejectsForeignExportsAndSkipsInvalidSites() {
        val storage = SiteStorage(newDir(), FakeCipher())
        assertThrows(ImportException::class.java) { storage.importSitesJson("not json") }
        assertThrows(ImportException::class.java) {
            storage.importSitesJson("{\"format\":\"SomethingElse\",\"sites\":[]}")
        }
        val result = storage.importSitesJson(
            "{\"sites\":[{\"host\":\"\",\"name\":\"bad\"},{\"host\":\"good.example.com\",\"port\":99999,\"protocol\":\"weird\"}]}"
        )
        assertEquals(1, result.skipped)
        assertEquals(1, result.sites.size)
        assertEquals(21, result.sites[0].port)
        assertEquals("ftp", result.sites[0].protocol)
        assertEquals("good.example.com", result.sites[0].name)
    }

    @Test
    fun makesUniqueNamesAndRoundTripsJsonEscapes() {
        assertEquals("Prod (3)", SiteStorage.makeUniqueName("Prod", listOf("Prod", "Prod (2)")))
        assertEquals("New", SiteStorage.makeUniqueName("New", listOf("Prod", "Prod (2)")))
        val tricky = "line1\nline2 \"quoted\" \\ path \u0001"
        val parsed = Json.parse(Json.stringify(mapOf("value" to tricky, "n" to 42, "flag" to true, "list" to listOf(1, 2, null))))
            .asJsonObject()!!
        assertEquals(tricky, parsed["value"])
        assertEquals(42L, parsed["n"])
        assertEquals(true, parsed["flag"])
        assertNotNull(parsed["list"])
    }

    private fun sampleSites(): List<SiteProfile> = listOf(
        SiteProfile(
            id = "a", name = "Production", host = "prod.example.com", username = "deploy",
            password = "prod-secret", remotePath = "/var/www/", protocol = "ftps"
        ),
        SiteProfile(
            id = "b", name = "Local test", host = "127.0.0.1", port = 2121, username = "test",
            password = "test-secret"
        )
    )
}
