package com.ainasa.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.domain.Fmt
import com.ainasa.domain.MixDef
import com.ainasa.domain.MixEngine
import com.ainasa.domain.Selector


import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** SPEC §14.7 (enasa: Mixa) */
@Composable
fun MixEditorScreen(initial: MixDef?, close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val lib by g.store.lib.collectAsState()
    var mix by remember { mutableStateOf(initial ?: MixDef()) }
    val engine = remember { MixEngine() }
    var result by remember { mutableStateOf<MixEngine.Result?>(null) }
    var computing by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()

    LaunchedEffect(mix, lib) {
        computing = true
        delay(150)
        val m = mix
        result = withContext(Dispatchers.Default) { synchronized(engine) { engine.evaluate(lib, m) } }
        computing = false
    }

    fun addSources(kind: PickKind) = g.ui.launch {
        val r = core.flows.pick(PickRequest(kind, forPlaylist = false, persist = true)) ?: return@launch
        val pr = g.ui.progress("adding mp3(s) to selection")
        mix = mix.addSources(r.folders, r.selectors)
        pr.close()
    }

    Column(Modifier.fillMaxSize()) {
        if (computing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = p.text, trackColor = p.border)
        else Box(Modifier.height(2.dp))
        val shown = result?.shown ?: emptyList()
        val countText = when {
            !mix.hasSources -> "add songs with buttons above or load a mix"
            result != null && shown.isEmpty() -> "no songs apply to these filters"
            else -> if (shown.size == 1) "1 song" else "${shown.size} songs"
        }
        Txt(countText, 15.sp, modifier = Modifier.fillMaxWidth().padding(4.dp), align = TextAlign.Center)
        Sep()
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(shown, key = { it.file.id }) { r ->
                SongRow(r.file, path = r.rankingText, now = now)
                Sep()
            }
        }
        Sep()
        Row {
            Bttn("+ all", Modifier.weight(1f)) {
                g.ui.launch {
                    val fs = lib.folders
                    val i = g.ui.choose("choose folder", null, fs.map { f ->
                        Choice(f.name, listOf(f.color), suffix = { "(${lib.files.count { it.folder?.id == f.id }})" to emptyList() })
                    }) ?: return@launch
                    mix = mix.addSources(listOf(fs[i].name), listOf(Selector.ALL))
                }
            }
            Bttn("+ artist", Modifier.weight(1f)) { addSources(PickKind.ARTIST) }
            Bttn("+ album", Modifier.weight(1f)) { addSources(PickKind.ALBUM) }
            Bttn("+ song", Modifier.weight(1f)) { addSources(PickKind.TITLE) }
            Bttn("+ genre", Modifier.weight(1f)) { addSources(PickKind.GENRE) }
        }
        // source chips
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            for ((ei, e) in mix.foldersMp3KongsList.withIndex()) {
                val colors = e.foldernames.mapNotNull { n -> lib.folder(n)?.color }
                for ((si, s) in e.mp3Kongs.withIndex()) {
                    Box(
                        Modifier.padding(2.dp).border(hair, p.border).clickable {
                            g.ui.launch {
                                val pr = g.ui.progress("removing mp3(s) from selection")
                                mix = mix.removeSource(ei, si)
                                pr.close()
                            }
                        }.padding(horizontal = 6.dp, vertical = 4.dp),
                    ) { ColorTxt(s.text, colors, 13.sp) }
                }
            }
        }
        // range sliders
        val ff = mix.filterFactors
        val b = result?.bounds
        fun rel(v: Double?) = if (v == null) "" else Fmt.rel(v.toLong(), now)
        RangeRow("load date", ff.minLoadDate, ff.maxLoadDate, if (b?.loadLo == null) "" else "${rel(b.loadLo)} to ${rel(b.loadHi)}") { lo, hi ->
            mix = mix.copy(filterFactors = ff.copy(minLoadDate = lo, maxLoadDate = hi))
        }
        RangeRow("play date", ff.minPlayDate, ff.maxPlayDate, if (b?.playLo == null) "" else "${rel(b.playLo)} to ${rel(b.playHi)}") { lo, hi ->
            mix = mix.copy(filterFactors = ff.copy(minPlayDate = lo, maxPlayDate = hi))
        }
        RangeRow("play count", ff.minPlayCount, ff.maxPlayCount, if (b == null) "" else "${b.countLo.roundToInt()}x to ${b.countHi.roundToInt()}x") { lo, hi ->
            mix = mix.copy(filterFactors = ff.copy(minPlayCount = lo, maxPlayCount = hi))
        }
        RangeRow("esteem", ff.minEsteem, ff.maxEsteem, if (b == null) "" else "${b.esteemLo.roundToInt()}% to ${b.esteemHi.roundToInt()}%") { lo, hi ->
            mix = mix.copy(filterFactors = ff.copy(minEsteem = lo, maxEsteem = hi))
        }
        // sorting
        val so = mix.sorting
        fun cyc(v: Int) = when (v) { 0 -> 1; 1 -> -1; else -> 0 }
        fun arrow(v: Int) = when (v) { 1 -> " ↑"; -1 -> " ↓"; else -> "" }
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            Bttn("load\ndate" + arrow(so.sortByLoadDate), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { mix = mix.copy(sorting = so.copy(sortByLoadDate = cyc(so.sortByLoadDate))) }
            Bttn("play\ndate" + arrow(so.sortByPlayDate), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { mix = mix.copy(sorting = so.copy(sortByPlayDate = cyc(so.sortByPlayDate))) }
            Bttn("play\ncount" + arrow(so.sortByPlayCount), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { mix = mix.copy(sorting = so.copy(sortByPlayCount = cyc(so.sortByPlayCount))) }
            Bttn("esteem" + arrow(so.sortByEsteem), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { mix = mix.copy(sorting = so.copy(sortByEsteem = cyc(so.sortByEsteem))) }
            val r = so.sortRandomly
            Bttn("random" + (if (r >= 0.4) " ↑" else if (r > 0.0) " ↓" else ""), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) {
                mix = mix.copy(sorting = so.copy(sortRandomly = if (r == 0.0) 0.2 else if (r < 0.3) 0.4 else 0.0))
            }
        }
        Row {
            Bttn("load", Modifier.weight(1f)) {
                g.ui.launch {
                    val mixes = g.store.read { g.store.mixes() }
                    if (mixes.isEmpty()) {
                        g.ui.message("no", "no mix found in storage"); return@launch
                    }
                    val i = g.ui.choose("pick a mix", null, mixes.map { Choice(it.name ?: "") }) ?: return@launch
                    mix = mixes[i]
                }
            }
            if (mix.hasSources) {
                Bttn("save", Modifier.weight(1f)) { g.ui.launch { mix = saveMix(g, mix) ?: mix } }
                Bttn("play", Modifier.weight(1f)) {
                    g.ui.launch {
                        val files = result?.files ?: emptyList()
                        if (files.isEmpty()) {
                            g.toast("no songs in the mix"); return@launch
                        }
                        if (core.flows.mp3sForPlaylist(files, mix.name?.let { "mix: $it" } ?: "nameless mix")) close(null)
                    }
                }
            }
        }
    }
}

@Composable
private fun RangeRow(label: String, lo: Double, hi: Double, caption: String, onChange: (Double, Double) -> Unit) {
    val p = pal
    Column(Modifier.padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(label, 13.sp, modifier = Modifier.weight(1f))
            Txt(caption, 13.sp)
        }
        ThinRangeSlider((lo * 10).roundToInt(), (hi * 10).roundToInt(), 10) { a, b -> onChange(a / 10.0, b / 10.0) }
    }
}

/** SPEC §14.7 save; returns the mix with its (new) name */
suspend fun saveMix(g: com.ainasa.AppGraph, mix: MixDef): MixDef? {
    val ui = g.ui
    val store = g.store
    if (!mix.hasSources) {
        g.toast("nothing to save"); return null
    }
    val name0 = mix.name
    if (name0 != null && ui.polar("overwrite?", "..and replace $name0?")) {
        store.saveMix(mix)
        g.toast("mix $name0 saved")
        return mix
    }
    val names = store.read { store.mixNames() }
    val name = if (names.isEmpty()) ui.textInput("give it a name", null, "") else {
        when (val r = ui.choices("give it a name", null, names.map { Choice(it) }, textInputDefault = "")) {
            is ChoiceResult.Picked -> names[r.index]
            is ChoiceResult.Typed -> r.text.trim()
            null -> null
        }
    }
    if (name.isNullOrBlank()) return null
    if (names.any { it.equals(name, true) } && !ui.polar("overwrite?", "and replace $name?")) return null
    val m = mix.copy(name = name)
    store.saveMix(m)
    g.toast("mix $name saved")
    return m
}

/** SPEC §14.9 */
@Composable
fun MixManagerScreen(@Suppress("UNUSED_PARAMETER") close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    var tick by remember { mutableStateOf(0) }
    val backup by g.settings.prefs.collectAsState()
    LaunchedEffect(tick) { names = g.store.read { g.store.mixNames() } }
    fun refresh() { tick++ }
    ManagerFrame(
        backup.let { g.settings.backupFolder },
        onMenu = {
            g.ui.launch {
                val c = listOf("select backup folder", "export mixes (${names.size})", "import mixes", "wipe mixes")
                when (g.ui.choose("menu", null, c.map { Choice(it) })) {
                    0 -> core.backups.selectBackupFolderS()
                    1 -> core.backups.exportMixes().join()
                    2 -> core.backups.importMixes().join()
                    3 -> if (g.ui.polar("really?", "do you want to delete all mixes?")) g.store.wipeMixes()
                }
                refresh()
            }
        },
    ) {
        items(names, key = { it }) { n ->
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(n, 17.sp, modifier = Modifier.weight(1f).padding(end = 6.dp))
                Bttn("rename") {
                    g.ui.launch {
                        val nn = g.ui.textInput("rename", "enter a new name for the mix", n) ?: return@launch
                        if (nn.isBlank() || nn == n) return@launch
                        if (names.any { it.equals(nn, true) && it != n } && !g.ui.polar("overwrite?", "and replace $nn?")) return@launch
                        g.store.renameMix(n, nn)
                        refresh()
                    }
                }
                Bttn("open") {
                    g.ui.launch {
                        val m = g.store.read { g.store.mix(n) } ?: return@launch
                        core.flows.openMixEditor(m)
                    }
                }
                Bttn("delete") {
                    g.ui.launch {
                        if (g.ui.polar("really?", "do you want to delete the mix $n?")) {
                            g.store.deleteMix(n); refresh()
                        }
                    }
                }
            }
            Sep()
        }
    }
}
