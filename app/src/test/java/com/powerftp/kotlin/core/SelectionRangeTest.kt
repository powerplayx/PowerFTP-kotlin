package com.powerftp.kotlin.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionRangeTest {
    private val entries = listOf(
        FileEntry("a.txt", false),
        FileEntry("b.txt", false),
        FileEntry("c.txt", false),
        FileEntry("d.txt", false)
    )

    @Test fun forwardRangeIsChecked() {
        assertEquals(
            setOf("b.txt", "c.txt", "d.txt"),
            checkedRange(entries, emptySet(), "b.txt", "d.txt")
        )
    }

    @Test fun reverseRangeIsCheckedAndExistingChecksStay() {
        assertEquals(
            setOf("a.txt", "b.txt", "c.txt", "d.txt"),
            checkedRange(entries, setOf("d.txt"), "c.txt", "a.txt")
        )
    }

    @Test fun missingAnchorStillChecksTarget() {
        assertEquals(
            setOf("missing.txt", "b.txt"),
            checkedRange(entries, setOf("missing.txt"), "missing.txt", "b.txt")
        )
    }
}
