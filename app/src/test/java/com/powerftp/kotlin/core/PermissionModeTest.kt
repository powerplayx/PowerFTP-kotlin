package com.powerftp.kotlin.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PermissionModeTest {
    @Test
    fun normalizesThreeAndFourDigitModes() {
        assertEquals("0755", normalizeUnixMode("755"))
        assertEquals("0755", normalizeUnixMode("0755"))
        assertEquals("1777", normalizeUnixMode("1777"))
        assertEquals("0644", normalizeUnixMode(" 644 "))
        assertEquals("0000", normalizeUnixMode("0000"))
    }

    @Test
    fun rejectsNonOctalAndOutOfRangeModes() {
        assertNull(normalizeUnixMode(""))
        assertNull(normalizeUnixMode("75"))
        assertNull(normalizeUnixMode("07555"))
        assertNull(normalizeUnixMode("888"))
        assertNull(normalizeUnixMode("rwxr-xr-x"))
        assertNull(normalizeUnixMode("10000"))
    }
}
