package com.powerftp.kotlin.core

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListingParserTest {
    @Test
    fun parsesUnixAndDosListings() {
        val listing =
            "total 24\r\n" +
                "-rw-r--r--+   1 ftp      ftp          1234 Jan 02 12:34 readme.txt\r\n" +
                "drwxr-xr-x    2 ftp      ftp          4096 Dec 14 17:50 My Folder\r\n" +
                "lrwxrwxrwx    1 ftp      ftp             7 Jan 01  2024 latest -> releases/2024\r\n" +
                "-rw-r--r-- 1 1000 1000 4321 Jan 02 2024 file with spaces.txt\r\n" +
                "01-02-24  03:04PM       <DIR>          Docs\r\n" +
                "01-02-2024  03:04PM              9876 report.pdf\r\n" +
                "garbage line that should be ignored\r\n"
        val entries = ListingParser.parse(listing)
        assertEquals(6, entries.size)
        assertEquals("readme.txt", entries[0].name)
        assertFalse(entries[0].isDirectory)
        assertEquals(1234L, entries[0].size)
        assertEquals("-rw-r--r--+", entries[0].permission)
        assertEquals("ftp", entries[0].owner)
        val readmeTime = Calendar.getInstance().apply { timeInMillis = entries[0].modified }
        assertEquals(12, readmeTime.get(Calendar.HOUR_OF_DAY))
        assertEquals(34, readmeTime.get(Calendar.MINUTE))
        assertEquals("My Folder", entries[1].name)
        assertTrue(entries[1].isDirectory)
        assertEquals("drwxr-xr-x", entries[1].permission)
        assertEquals("ftp", entries[1].owner)
        assertEquals("latest", entries[2].name)
        assertEquals("lrwxrwxrwx", entries[2].permission)
        assertEquals(2024, Calendar.getInstance().apply { timeInMillis = entries[2].modified }.get(Calendar.YEAR))
        assertEquals("file with spaces.txt", entries[3].name)
        assertEquals(4321L, entries[3].size)
        assertEquals("-rw-r--r--", entries[3].permission)
        assertEquals("1000", entries[3].owner)
        assertEquals("Docs", entries[4].name)
        assertTrue(entries[4].isDirectory)
        assertEquals("", entries[4].permission)
        assertEquals("", entries[4].owner)
        assertEquals("report.pdf", entries[5].name)
        assertEquals(9876L, entries[5].size)
        assertEquals("", entries[5].permission)
        assertEquals("", entries[5].owner)
        assertEquals(15, Calendar.getInstance().apply { timeInMillis = entries[5].modified }.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun ignoresEmptyAndTotalLines() {
        assertEquals(0, ListingParser.parse("").size)
        assertEquals(0, ListingParser.parse("total 0\r\n").size)
        assertNull(ListingParser.tryParseLine(null))
    }

    @Test
    fun parsesMlsdFactsIncludingSpaces() {
        val line = "type=file;size=123;modify=20240102123456;perm=r;UNIX.mode=0644;UNIX.owner=www-data; name with space.txt"
        val entry = ListingParser.parseMlsdLine(line)!!
        assertEquals("name with space.txt", entry.name)
        assertFalse(entry.isDirectory)
        assertEquals(123L, entry.size)
        assertEquals("-rw-r--r--", entry.permission)
        assertEquals("www-data", entry.owner)
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = entry.modified }
        assertEquals(2024, calendar.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, calendar.get(Calendar.MONTH))
        assertEquals(2, calendar.get(Calendar.DAY_OF_MONTH))
        assertEquals(12, calendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(34, calendar.get(Calendar.MINUTE))
        assertEquals(56, calendar.get(Calendar.SECOND))
    }

    @Test
    fun mlsdSkipsParentEntriesAndParsesDirectories() {
        val listing = "type=cdir;modify=20240101000000; .\r\ntype=dir;modify=20240101000000;UNIX.mode=0755;UNIX.owner=root; Sub\r\n"
        val entries = ListingParser.parseMlsd(listing)
        assertEquals(1, entries.size)
        assertEquals("Sub", entries[0].name)
        assertTrue(entries[0].isDirectory)
        assertEquals("drwxr-xr-x", entries[0].permission)
        assertEquals("root", entries[0].owner)
    }

    @Test
    fun parsesMlsdSpecialModeBitsAndUidFallback() {
        val file = ListingParser.parseMlsdLine("type=file;UNIX.mode=4755;UNIX.uid=1000; tool")!!
        assertEquals("-rwsr-xr-x", file.permission)
        assertEquals("1000", file.owner)
        val stickyFolder = ListingParser.parseMlsdLine("type=dir;UNIX.mode=1777; shared")!!
        assertEquals("drwxrwxrwt", stickyFolder.permission)
        assertEquals("", stickyFolder.owner)
    }

    @Test
    fun marksDotEntriesHiddenInListAndMlsd() {
        val dotFile = ListingParser.tryParseLine("-rw-r--r-- 1 ftp ftp 12 Jan 02 12:34 .env")!!
        assertTrue(dotFile.isHidden)
        val plain = ListingParser.tryParseLine("-rw-r--r-- 1 ftp ftp 12 Jan 02 12:34 readme.txt")!!
        assertFalse(plain.isHidden)

        val mlsdFile = ListingParser.parseMlsdLine(
            "type=file;size=12;modify=20240102123456; .htaccess"
        )!!
        assertTrue(mlsdFile.isHidden)
        val mlsdDir = ListingParser.parseMlsdLine(
            "type=dir;modify=20240102123456; .git"
        )!!
        assertTrue(mlsdDir.isHidden)
        assertTrue(mlsdDir.isDirectory)
    }
}
