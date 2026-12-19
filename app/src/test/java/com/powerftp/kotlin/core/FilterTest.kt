package com.powerftp.kotlin.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FilterTest {
    private val entries = listOf(
        FileEntry("README.md", isDirectory = false),
        FileEntry("report.txt", isDirectory = false),
        FileEntry("report_2026.csv", isDirectory = false),
        FileEntry("data.bin", isDirectory = false),
        FileEntry("notes", isDirectory = false),
        FileEntry("Docs", isDirectory = true)
    )

    private fun names(query: String): List<String> =
        filterEntriesByName(entries, query).map { it.name }

    @Test
    fun plainQueryStillMatchesSubstringsIgnoringCase() {
        assertEquals(listOf("README.md"), names("read"))
        assertEquals(listOf("report.txt", "report_2026.csv"), names("REPORT"))
    }

    @Test
    fun starMatchesAnyRunOfCharacters() {
        assertEquals(listOf("report.txt", "report_2026.csv"), names("report*"))
        assertEquals(listOf("README.md"), names("*.md"))
        assertEquals(listOf("report_2026.csv"), names("report_*"))
    }

    @Test
    fun questionMatchesOneCharacter() {
        assertEquals(listOf("notes"), names("note?"))
        assertEquals(listOf("data.bin"), names("????.bin"))
        assertEquals(emptyList<String>(), names("report?"))
    }

    @Test
    fun starDotStarMatchesEveryName() {
        assertEquals(entries.map { it.name }, names("*.*"))
        assertEquals(entries.map { it.name }, names("*"))
    }

    @Test
    fun regexCharactersInPlainQueriesAreLiteral() {
        assertEquals(listOf("report_2026.csv"), names("report_2026"))
        assertEquals(listOf("report_2026.csv"), names("report_2026.*"))
        assertEquals(listOf("data.bin"), names("data.b?n"))
    }
}
