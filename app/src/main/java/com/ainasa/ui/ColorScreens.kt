package com.ainasa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.datastore.preferences.core.Preferences
import com.ainasa.data.Settings
import com.ainasa.domain.ColorPreset
import com.ainasa.domain.ColorRole
import com.ainasa.domain.Themes

/** the four uses of a preset (SPEC §14.1a) */
private class Use(val title: String, val summary: String, val key: Preferences.Key<String>, val fallback: String, val get: (Settings) -> String)

private val USES = listOf(
    Use("day", "while the phone is in light mode", Settings.K.ThemeDay, Themes.DEFAULT_DAY) { it.themeDay },
    Use("night", "while the phone is in dark mode", Settings.K.ThemeNight, Themes.DEFAULT_NIGHT) { it.themeNight },
    Use("widget", "always, day and night", Settings.K.ThemeWidget, Themes.DEFAULT_WIDGET) { it.themeWidget },
    Use("notification", "always, day and night", Settings.K.ThemeNotification, Themes.DEFAULT_NOTIFICATION) { it.themeNotification },
)

/** SPEC §14.1a: settings → colours: which preset is used where, and the presets */
@Composable
fun ColorsScreen() {
    val g = LocalCore.current.g
    val st = g.settings
    val prefs by st.prefs.collectAsState()
    prefs.hashCode()
    val presets = st.colorPresets
    val night = isSystemInDarkTheme()
    LazyColumn(Modifier.fillMaxSize()) {
        item { SectionHeader("colours", center = true) }
        items(USES, key = { it.title }) { u ->
            val used = Themes.find(presets, u.get(st), u.fallback)
            Row(
                Modifier.fillMaxWidth().clickable {
                    g.ui.launch {
                        val i = g.ui.choose(u.title, "colour preset", presets.map { Choice(it.name) }) ?: return@launch
                        st.set(u.key, presets[i].name)
                    }
                }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt(u.title, 18.sp)
                    Txt(u.summary, 14.sp)
                }
                Txt(used.name, 18.sp)
            }
            Sep()
        }
        item { SectionHeader("presets", sub = "tap one to change it") }
        items(presets, key = { it.name.lowercase() }) { pr ->
            val uses = USES.filter { Themes.find(presets, it.get(st), it.fallback).name.equals(pr.name, true) }.joinToString(", ") { it.title }
            Row(
                Modifier.fillMaxWidth().clickable { g.ui.open("preset") { close -> PresetEditor(pr.name, close) } }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt(pr.name, 18.sp)
                    if (uses.isNotEmpty()) Txt(uses, 14.sp)
                }
                Swatches(pr)
            }
            Sep()
        }
        item {
            Row(Modifier.fillMaxWidth().padding(6.dp)) {
                Bttn("add preset", Modifier.weight(1f)) {
                    g.ui.launch {
                        val base = Themes.find(presets, if (night) st.themeNight else st.themeDay, if (night) Themes.DEFAULT_NIGHT else Themes.DEFAULT_DAY)
                        val name = askName(g, "new preset", "a copy of '${base.name}' named", Themes.freeName(presets, "${base.name} 2"), presets) ?: return@launch
                        st.setColorPresets(st.colorPresets + base.copy(name = name))
                        g.ui.open("preset") { close -> PresetEditor(name, close) }
                    }
                }
                Bttn("restore built-in presets", Modifier.weight(1f)) {
                    g.ui.launch {
                        val names = Themes.BUILT_IN.joinToString(", ") { it.name }
                        if (!g.ui.polar("restore built-in presets", "$names get their original colours back (and come back if deleted). Your own presets stay.")) return@launch
                        st.setColorPresets(Themes.restoreBuiltIn(st.colorPresets))
                    }
                }
            }
        }
    }
}

/** a name that is not empty and not used by another preset (names are not case-sensitive), or null */
private suspend fun askName(g: com.ainasa.AppGraph, header: String, message: String, default: String, presets: List<ColorPreset>, own: String? = null): String? {
    var msg = message
    while (true) {
        val n = g.ui.textInput(header, msg, default) ?: return null
        if (n.isEmpty()) return null
        if (presets.none { it.name.equals(n, true) && !it.name.equals(own, true) }) return n
        msg = "'$n' exists already. $message"
    }
}

@Composable
private fun Swatches(pr: ColorPreset) {
    Row {
        for (r in ColorRole.entries) {
            Box(Modifier.padding(1.dp).size(18.dp).background(Color(pr[r])).border(hair, pal.border))
        }
    }
}

/** the preset's colours on a small mock-up of a screen */
@Composable
private fun Preview(pr: ColorPreset) {
    val p = paletteOf(pr)
    Column(Modifier.fillMaxWidth().padding(10.dp).border(hair, p.border).background(p.bg)) {
        Row(Modifier.fillMaxWidth().background(p.header).padding(6.dp)) { Txt("header", 17.sp, p.text, bold = true) }
        Column(Modifier.padding(6.dp)) {
            Txt("[genre]", 15.sp, p.text)
            Txt("artist", 15.sp, p.text)
            Txt("01.  title (a folder colour)", 15.sp, p.folder(0xFF2E7D32.toInt()), bold = true)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Column(Modifier.fillMaxWidth().background(p.current).padding(6.dp)) {
            Txt("highlighted row, widget, notification", 15.sp, p.text)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Txt("a warning", 15.sp, p.warn, modifier = Modifier.padding(6.dp))
    }
}

/** SPEC §14.1a: one preset: its colours, rename, copy, delete */
@Composable
fun PresetEditor(initialName: String, close: (Any?) -> Unit) {
    val g = LocalCore.current.g
    val st = g.settings
    val prefs by st.prefs.collectAsState()
    prefs.hashCode()
    var name by remember { mutableStateOf(initialName) }
    val presets = st.colorPresets
    val pr = presets.firstOrNull { it.name.equals(name, true) }
    if (pr == null) {
        LaunchedEffect(Unit) { close(null) }
        return
    }

    fun save(n: ColorPreset) = st.setColorPresets(st.colorPresets.map { if (it.name.equals(pr.name, true)) n else it })

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SectionHeader(pr.name, center = true)
        Preview(pr)
        for (r in ColorRole.entries) {
            Row(
                Modifier.fillMaxWidth().clickable {
                    g.ui.launch {
                        val c: Int = g.ui.screen("colour", dialog = true) { cl -> ColorEditor(r.label, pr[r], cl) } ?: return@launch
                        st.setColorPresets(st.colorPresets.map { if (it.name.equals(pr.name, true)) it.with(r, c) else it })
                    }
                }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).background(Color(pr[r])).border(hair, pal.border))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Txt(r.label, 18.sp)
                    Txt(Themes.hex(pr[r]), 14.sp)
                }
            }
            Sep()
        }
        Row(Modifier.fillMaxWidth().padding(6.dp)) {
            Bttn("rename", Modifier.weight(1f)) {
                g.ui.launch {
                    val n = askName(g, "rename preset", "new name", pr.name, st.colorPresets, own = pr.name) ?: return@launch
                    save(pr.copy(name = n))
                    for (u in USES) if (u.get(st).equals(pr.name, true)) st.set(u.key, n)
                    name = n
                }
            }
            Bttn("copy", Modifier.weight(1f)) {
                g.ui.launch {
                    val l = st.colorPresets
                    val n = askName(g, "copy preset", "name of the copy", Themes.freeName(l, "${pr.name} 2"), l) ?: return@launch
                    st.setColorPresets(l + pr.copy(name = n))
                    name = n
                }
            }
            Bttn("delete", Modifier.weight(1f)) {
                g.ui.launch {
                    val l = st.colorPresets
                    if (l.size <= 1) return@launch g.ui.message("delete preset", "The last preset cannot be deleted.")
                    if (!g.ui.polar("delete preset", "Delete '${pr.name}'?")) return@launch
                    st.setColorPresets(l.filterNot { it.name.equals(pr.name, true) })
                    for (u in USES) if (u.get(st).equals(pr.name, true)) st.set(u.key, null)
                    close(null)
                }
            }
            Bttn("close", Modifier.weight(1f)) { close(null) }
        }
    }
}

/** SPEC §14.1a: hue, saturation and lightness sliders, or the colour typed as hex */
@Composable
fun ColorEditor(title: String, initial: Int, close: (Int?) -> Unit) {
    val g = LocalCore.current.g
    val hsl = remember { FloatArray(3).also { ColorUtils.colorToHSL(initial, it) } }
    var h by remember { mutableFloatStateOf(hsl[0]) }
    var s by remember { mutableFloatStateOf(hsl[1] * 100) }
    var l by remember { mutableFloatStateOf(hsl[2] * 100) }
    // the exact colour until a slider moves (HSL round trips can be off by one)
    var exact by remember { mutableStateOf<Int?>(initial or ColorPreset.OPAQUE) }
    val c = exact ?: (ColorUtils.HSLToColor(floatArrayOf(h, s / 100, l / 100)) or ColorPreset.OPAQUE)
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        Txt(title, 20.sp, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(56.dp).border(hair, pal.border)) {
            Box(Modifier.weight(1f).fillMaxSize().background(Color(initial)))
            Box(Modifier.weight(1f).fillMaxSize().background(Color(c)))
        }
        Txt(Themes.hex(c) + "  (tap to type)", 17.sp, modifier = Modifier.fillMaxWidth().clickable {
            g.ui.launch {
                var msg = "as hex, e.g. #B4B4B4"
                while (true) {
                    val t = g.ui.textInput(title, msg, Themes.hex(c)) ?: return@launch
                    val v = Themes.parseHex(t)
                    if (v == null) {
                        msg = "'$t' is not a colour. As hex, e.g. #B4B4B4"; continue
                    }
                    val x = FloatArray(3).also { ColorUtils.colorToHSL(v, it) }
                    h = x[0]; s = x[1] * 100; l = x[2] * 100
                    exact = v
                    return@launch
                }
            }
        }, align = TextAlign.Center)
        Txt("hue  ${h.toInt()}°", 15.sp, modifier = Modifier.padding(top = 10.dp))
        ThinSlider(h, 360f, onChange = { h = it; exact = null })
        Txt("saturation  ${s.toInt()} %", 15.sp)
        ThinSlider(s, 100f, onChange = { s = it; exact = null })
        Txt("lightness  ${l.toInt()} %", 15.sp)
        ThinSlider(l, 100f, onChange = { l = it; exact = null })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Bttn("cancel", Modifier.weight(1f)) { close(null) }
            Bttn("ok", Modifier.weight(1f)) { close(c) }
        }
    }
}
