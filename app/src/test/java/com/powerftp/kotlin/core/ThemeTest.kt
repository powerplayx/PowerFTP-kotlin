package com.powerftp.kotlin.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeTest {
    @Test
    fun defaultsByDeviceTypeAndKeepsSavedChoice() {
        assertEquals("blue", resolveInitialTheme("", isTelevision = false))
        assertEquals("dark", resolveInitialTheme("", isTelevision = true))
        assertEquals("light", resolveInitialTheme("light", isTelevision = true))
        assertEquals("dark", resolveInitialTheme("dark", isTelevision = false))
        assertEquals("blue", resolveInitialTheme("blue", isTelevision = true))
    }
}
