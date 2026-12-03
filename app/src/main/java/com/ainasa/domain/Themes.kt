package com.ainasa.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** SPEC §14.1a: the colours the GUI, the widget and the notification are drawn with */
enum class ColorRole(val label: String) {
    BG("background"),
    TEXT("text and icons"),
    BORDER("lines and borders"),
    HEADER("headers"),
    HIGHLIGHT("highlight, widget, notification"),
    WARN("warnings"),
}

/** a named set of colours, one ARGB value per [ColorRole] (in that order) */
@Serializable
data class ColorPreset(val name: String, val colors: List<Int>) {
    operator fun get(r: ColorRole): Int = colors.getOrElse(r.ordinal) { Themes.DARK.colors[r.ordinal] }

    fun with(r: ColorRole, argb: Int) = copy(colors = ColorRole.entries.map { if (it == r) argb or OPAQUE else get(it) })

    companion object {
        const val OPAQUE = 0xFF shl 24
    }
}

object Themes {
    private fun p(name: String, vararg rgb: Long) = ColorPreset(name, rgb.map { (it or 0xFF000000L).toInt() })

    val LIGHT = p("light", 0xFFFFFF, 0x848484, 0xDADADA, 0xF4F4F4, 0xEEEEEE, 0x8B0000)
    val DARK = p("dark", 0x000000, 0xB4B4B4, 0x3A3A3A, 0x1A1A1A, 0x262626, 0xE57373)

    /** the presets ainasa comes with; the user can change, delete and add presets freely */
    val BUILT_IN = listOf(
        LIGHT,
        DARK,
        p("sepia", 0xF4ECD8, 0x6B5544, 0xD9C9A8, 0xEADFC4, 0xE2D3B0, 0xA0302A),
        p("night red", 0x000000, 0xB03A2E, 0x3A100C, 0x160504, 0x240806, 0xFF8F00),
        p("midnight blue", 0x0B1220, 0xA9B8D0, 0x2A3A55, 0x131D30, 0x1C2940, 0xE57373),
        p("forest", 0x0F1A12, 0xA8C3A0, 0x2E4532, 0x16241A, 0x1F3324, 0xE57373),
        p("high contrast", 0x000000, 0xFFFFFF, 0x808080, 0x202020, 0x333333, 0xFF5252),
    )

    const val DEFAULT_DAY = "light"
    const val DEFAULT_NIGHT = "dark"
    const val DEFAULT_WIDGET = "dark"
    const val DEFAULT_NOTIFICATION = "dark"

    private val json = Json { ignoreUnknownKeys = true }

    /** the stored presets; the built-in ones when nothing (valid) is stored */
    fun parse(s: String?): List<ColorPreset> {
        if (s.isNullOrBlank()) return BUILT_IN
        val l = try {
            json.decodeFromString<List<ColorPreset>>(s)
        } catch (_: Exception) {
            return BUILT_IN
        }
        val ok = l.filter { it.name.isNotBlank() }.map { pr -> ColorPreset(pr.name, ColorRole.entries.map { pr[it] or ColorPreset.OPAQUE }) }
        return ok.distinctBy { it.name.lowercase() }.ifEmpty { BUILT_IN }
    }

    fun encode(l: List<ColorPreset>): String = json.encodeToString(l)

    /** names are not case-sensitive (SPEC §3.3a); a missing preset falls back to [fallback], then to the first */
    fun find(l: List<ColorPreset>, name: String?, fallback: String): ColorPreset =
        l.firstOrNull { it.name.equals(name, true) } ?: l.firstOrNull { it.name.equals(fallback, true) } ?: l.firstOrNull() ?: DARK

    /** puts the built-in presets back in their original colours; the user's own presets stay */
    fun restoreBuiltIn(l: List<ColorPreset>): List<ColorPreset> {
        val builtIn = BUILT_IN.associateBy { it.name.lowercase() }
        val kept = l.map { builtIn[it.name.lowercase()] ?: it }
        return kept + BUILT_IN.filter { b -> kept.none { it.name.equals(b.name, true) } }
    }

    /** a name not used yet: "name", "name 2", "name 3" … */
    fun freeName(l: List<ColorPreset>, base: String): String {
        if (l.none { it.name.equals(base, true) }) return base
        var i = 2
        while (l.any { it.name.equals("$base $i", true) }) i++
        return "$base $i"
    }

    fun hex(argb: Int) = "#%06X".format(argb and 0xFFFFFF)

    /** "#B4B4B4", "b4b4b4", "#bbb" → opaque ARGB, else null */
    fun parseHex(s: String): Int? {
        var h = s.trim().removePrefix("#")
        if (h.length == 3) h = h.map { "$it$it" }.joinToString("")
        if (h.length != 6 || h.any { it.lowercaseChar() !in "0123456789abcdef" }) return null
        return h.toInt(16) or ColorPreset.OPAQUE
    }

    /** relative luminance 0..1 (sRGB) */
    fun luminance(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(argb shr 16 and 0xFF) + 0.7152 * ch(argb shr 8 and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    /** a dark background: folder colours are lightened (SPEC §14.1), system bars get light icons */
    fun isDark(bg: Int) = luminance(bg) < 0.18
}
