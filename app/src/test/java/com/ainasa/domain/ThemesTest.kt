package com.ainasa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemesTest {
    @Test
    fun builtInsHaveEveryRoleAndUniqueNames() {
        for (p in Themes.BUILT_IN) assertEquals(p.name, ColorRole.entries.size, p.colors.size)
        assertEquals(Themes.BUILT_IN.size, Themes.BUILT_IN.map { it.name.lowercase() }.toSet().size)
    }

    @Test
    fun darkHasFiveGrays() {
        val grays = ColorRole.entries.filter { it != ColorRole.WARN }.map { Themes.DARK[it] }.toSet()
        assertEquals(5, grays.size)
    }

    @Test
    fun roundTrip() {
        val l = listOf(Themes.DARK, Themes.LIGHT.copy(name = "mine").with(ColorRole.TEXT, 0x123456))
        assertEquals(l, Themes.parse(Themes.encode(l)))
    }

    @Test
    fun nothingOrGarbageGivesBuiltIns() {
        assertEquals(Themes.BUILT_IN, Themes.parse(null))
        assertEquals(Themes.BUILT_IN, Themes.parse("not json"))
        assertEquals(Themes.BUILT_IN, Themes.parse("[]"))
    }

    @Test
    fun missingColoursAreFilledAndDuplicatesDropped() {
        val l = Themes.parse("""[{"name":"a","colors":[-1]},{"name":"A","colors":[]}]""")
        assertEquals(1, l.size)
        assertEquals(-1, l[0][ColorRole.BG])
        assertEquals(Themes.DARK[ColorRole.TEXT], l[0][ColorRole.TEXT])
    }

    @Test
    fun findIsCaseInsensitiveAndFallsBack() {
        val l = Themes.BUILT_IN
        assertEquals("dark", Themes.find(l, "DARK", "light").name)
        assertEquals("light", Themes.find(l, "gone", "light").name)
        assertEquals("x", Themes.find(listOf(Themes.DARK.copy(name = "x")), "gone", "light").name)
    }

    @Test
    fun restoreKeepsOwnPresetsAndResetsBuiltIns() {
        val changed = Themes.DARK.with(ColorRole.BG, 0x111111)
        val mine = Themes.DARK.copy(name = "mine")
        val r = Themes.restoreBuiltIn(listOf(mine, changed))
        assertEquals(mine, r[0])
        assertEquals(Themes.DARK, r[1])
        assertEquals(Themes.BUILT_IN.size + 1, r.size)
    }

    @Test
    fun freeName() {
        assertEquals("dark 2", Themes.freeName(Themes.BUILT_IN, "dark"))
        assertEquals("new", Themes.freeName(Themes.BUILT_IN, "new"))
    }

    @Test
    fun hex() {
        assertEquals("#B4B4B4", Themes.hex(0xFFB4B4B4.toInt()))
        assertEquals(0xFFB4B4B4.toInt(), Themes.parseHex(" b4b4b4 "))
        assertEquals(0xFFBBBBBB.toInt(), Themes.parseHex("#bbb"))
        assertNull(Themes.parseHex("#12345"))
        assertNull(Themes.parseHex("#GGGGGG"))
    }

    @Test
    fun darkness() {
        assertTrue(Themes.isDark(Themes.DARK[ColorRole.BG]))
        assertFalse(Themes.isDark(Themes.LIGHT[ColorRole.BG]))
        for (p in Themes.BUILT_IN.drop(2)) assertEquals(p.name, p.name != "sepia", Themes.isDark(p[ColorRole.BG]))
    }
}
