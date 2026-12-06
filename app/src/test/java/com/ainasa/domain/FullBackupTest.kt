package com.ainasa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FullBackupTest {
    @Test
    fun settingsKeepTheirTypes() {
        val values = mapOf<String, Any>(
            "PlayEventLimit" to 84, "TrackPosition" to 123_456_789_012L, "NoAudioHints" to true, "Ratio" to 0.5f, "Big" to 1.25,
            "Queue" to "{\"ids\":[1,2],\"origins\":[\"mix: a;b\",\"x\\ny\"]}", "Set" to setOf("a", "b"), "Empty" to "",
        )
        val back = FullBackup.decodeSettings(FullBackup.encodeSettings(values))
        assertEquals(values, back)
        for ((k, v) in values) assertEquals(k, v::class, back.getValue(k)::class)
    }

    @Test
    fun unknownTypesAreSkippedAndUnknownFormatsRefused() {
        val back = FullBackup.decodeSettings("""{"format": 1, "settings": {"A": {"int": 3}, "B": {"color": 5}, "C": {}}}""")
        assertEquals(mapOf<String, Any>("A" to 3), back)
        assertThrows(IllegalArgumentException::class.java) { FullBackup.decodeSettings("""{"format": 2, "settings": {}}""") }
    }

    @Test
    fun infoListsTheCounts() {
        val t = FullBackup.info("1.0", "2026-12-06_10.00", listOf("songs" to 3, "play events" to 7), 12)
        assertTrue(t.startsWith("ainasa backup\nmade on 2026-12-06_10.00 by ainasa 1.0\n"))
        assertTrue("songs: 3\nplay events: 7\nsettings: 12\n" in t)
    }
}
