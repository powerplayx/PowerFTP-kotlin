package com.powerftp.kotlin.core

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalTransferTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("powerftp-local-transfer").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun write(base: File, relative: String, text: String) {
        val file = File(base, relative)
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    @Test
    fun copyEntriesCopiesFoldersAndOverwritesExistingItems() {
        val sourceDir = File(root, "source").apply { mkdirs() }
        write(sourceDir, "report.txt", "new report")
        write(sourceDir, "docs/guide.txt", "guide")
        write(sourceDir, "docs/deep/notes.txt", "notes")
        val destinationDir = File(root, "destination").apply { mkdirs() }
        write(destinationDir, "report.txt", "old report")
        write(destinationDir, "docs/old.txt", "old docs")

        val source = FileLocalFs(sourceDir, root)
        val destination = FileLocalFs(destinationDir, root)
        LocalTransferEngine.copyEntries(source, source.listEntries(), destination)

        assertEquals("new report", File(destinationDir, "report.txt").readText())
        assertEquals("guide", File(destinationDir, "docs/guide.txt").readText())
        assertEquals("notes", File(destinationDir, "docs/deep/notes.txt").readText())
        assertFalse(File(destinationDir, "docs/old.txt").exists())
        assertTrue(File(sourceDir, "report.txt").exists())
        assertTrue(File(sourceDir, "docs/guide.txt").exists())
    }

    @Test
    fun moveEntriesCopiesThenRemovesTheSourceItems() {
        val sourceDir = File(root, "source").apply { mkdirs() }
        write(sourceDir, "single.txt", "one")
        write(sourceDir, "tree/leaf/data.txt", "data")
        val destinationDir = File(root, "destination").apply { mkdirs() }

        val source = FileLocalFs(sourceDir, root)
        val destination = FileLocalFs(destinationDir, root)
        LocalTransferEngine.moveEntries(source, source.listEntries(), destination)

        assertEquals("one", File(destinationDir, "single.txt").readText())
        assertEquals("data", File(destinationDir, "tree/leaf/data.txt").readText())
        assertEquals(0, sourceDir.listFiles()?.size ?: 0)
    }
}
