package com.ainasa.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.R
import com.ainasa.domain.EventStats
import com.ainasa.domain.Ev
import com.ainasa.domain.Fmt
import com.ainasa.domain.Lib
import com.ainasa.domain.Mp3
import com.ainasa.domain.Playevent
import com.ainasa.domain.SongKey

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ln
import kotlin.math.max

// ------------------------------------------------------------------ helpers

private const val HOUR = 3_600_000L

/** text drawn on a canvas, in the given colour */
private fun DrawScope.label(text: String, x: Float, y: Float, color: Color, sizeSp: Float = 10f, align: android.graphics.Paint.Align = android.graphics.Paint.Align.LEFT) {
    val paint = android.graphics.Paint().apply {
        this.color = color.toArgb(); textSize = sizeSp.sp.toPx(); isAntiAlias = true; textAlign = align
    }
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
}

/** how a song is shown in the stats: a file of it if there is one, else the song row of the database */
private fun songFile(lib: Lib, songId: Long): Mp3? =
    lib.filesBySong[songId]?.firstOrNull() ?: lib.songs[songId]?.let { Mp3(songId = it.id, artist = it.artist, titleUni = it.titleUni) }

private fun songText(m: Mp3?) = if (m == null) "<deleted song>" else m.artist + " - " + m.title

/** a song line with something on the right; tap: the song's play events, long press: into the queue */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StatSongRow(lib: Lib, songId: Long, left: String?, right: String, rightColor: Color = pal.text) {
    val core = LocalCore.current
    val p = pal
    val m = songFile(lib, songId)
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(enabled = m != null, onLongClick = { core.flows.queueSong(songId, "from stats") }) { m?.let { core.flows.editPlayevents(it) } }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (left != null) Txt(left, 14.sp, modifier = Modifier.width(78.dp))
        val colors = lib.filesBySong[songId].orEmpty().map { it.color }.distinct()
        ColorTxt(songText(m), colors.ifEmpty { listOf(0) }, 15.sp, modifier = Modifier.weight(1f))
        Txt(right, 14.sp, rightColor, align = TextAlign.End)
    }
    Sep()
}

private val ageMarks = listOf("1h" to 1.0, "1d" to 24.0, "1w" to 168.0, "1m" to 720.0, "3m" to 2160.0, "1y" to 8760.0, "3y" to 26280.0, "10y" to 87600.0, "20y" to 175200.0)

// ------------------------------------------------------------------ play-event view (SPEC §14.14)

/**
 * when the song was heard: x = age on a logarithmic scale (right edge = now), one tick per event,
 * height = percentage, below the limit in the warning colour; under it the number of plays so far
 */
@Composable
fun SongTimeline(events: List<Playevent>, limit: Int, now: Long, modifier: Modifier = Modifier) {
    val p = pal
    Canvas(modifier.fillMaxWidth().height(150.dp)) {
        val right = 30.dp.toPx()
        val w = size.width - right
        val plotH = 92.dp.toPx()
        val axisY = plotH + 14.dp.toPx()
        val cumTop = axisY + 6.dp.toPx()
        val cumH = size.height - cumTop - 2.dp.toPx()
        val oldest = events.minOfOrNull { it.date } ?: now
        val newest = events.maxOfOrNull { it.date } ?: now
        // log(1 + age / unit): the unit grows when the song has not been heard for long, so that
        // its history does not get squeezed to the left edge
        val unit = max(1.0, (now - newest).toDouble() / HOUR / 2)
        val maxH = max(48.0, (now - oldest).toDouble() / HOUR * 1.15)
        val lnMax = ln(1 + maxH / unit)
        fun xh(hours: Double) = (w * (1 - ln(1 + hours / unit) / lnMax)).toFloat()
        fun x(date: Long) = xh(max(0L, now - date).toDouble() / HOUR)
        fun y(pct: Int) = plotH - plotH * pct / 100f
        val faint = p.text.copy(alpha = 0.25f)
        for (pct in listOf(50, 100)) {
            drawLine(faint, Offset(0f, y(pct)), Offset(w, y(pct)), 1f)
            label("$pct%", w + 4.dp.toPx(), y(pct) + 4.dp.toPx(), p.text)
        }
        drawLine(p.text.copy(alpha = 0.4f), Offset(0f, y(limit)), Offset(w, y(limit)), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        label("limit", w + 4.dp.toPx(), y(limit) + 4.dp.toPx(), p.text, 9f)
        drawLine(faint, Offset(0f, plotH), Offset(w, plotH), 1f)
        // ticks
        val tw = 1.5f.dp.toPx()
        for (e in events) {
            val c = (if (e.percentage >= limit) p.text else p.warn).copy(alpha = 0.7f)
            drawLine(c, Offset(x(e.date), plotH), Offset(x(e.date), y(e.percentage)), tw)
        }
        // age axis
        var lastX = Float.MAX_VALUE
        label("now", w, axisY, p.text, align = android.graphics.Paint.Align.CENTER)
        lastX = w
        for ((name, h) in ageMarks) {
            if (h > maxH) break
            val px = xh(h)
            drawLine(faint, Offset(px, plotH), Offset(px, plotH + 3.dp.toPx()), 1f)
            if (lastX - px < 26.dp.toPx() || px < 8.dp.toPx()) continue
            label(name, px, axisY, p.text, align = android.graphics.Paint.Align.CENTER)
            lastX = px
        }
        // plays so far (a step line on the same time axis)
        val plays = events.filter { it.percentage >= limit }.sortedBy { it.date }
        if (plays.isNotEmpty()) {
            val n = plays.size
            var px = 0f
            var py = cumTop + cumH
            for ((i, e) in plays.withIndex()) {
                val nx = x(e.date)
                val ny = cumTop + cumH - cumH * (i + 1) / n
                drawLine(p.text, Offset(px, py), Offset(nx, py), 1.5f.dp.toPx())
                drawLine(p.text, Offset(nx, py), Offset(nx, ny), 1.5f.dp.toPx())
                px = nx; py = ny
            }
            drawLine(p.text, Offset(px, py), Offset(w, py), 1.5f.dp.toPx())
            label("$n", w + 4.dp.toPx(), cumTop + 9.dp.toPx(), p.text)
        }
    }
}

/** one bar per event (oldest left): the time since the event before it, logarithmic */
@Composable
fun SongGaps(events: List<Playevent>, limit: Int, modifier: Modifier = Modifier) {
    val p = pal
    val sorted = events.sortedBy { it.date }
    if (sorted.size < 2) {
        Txt("time between plays: needs two events", 13.sp, modifier = modifier.padding(6.dp))
        return
    }
    val gaps = EventStats.gaps(sorted.map { it.date })
    Canvas(modifier.fillMaxWidth().height(100.dp)) {
        val right = 30.dp.toPx()
        val w = size.width - right
        val h = size.height - 12.dp.toPx()
        val maxH = max(24.0, gaps.max().toDouble() / HOUR * 1.1)
        val lnMax = ln(1 + maxH)
        fun y(hours: Double) = (h - h * ln(1 + hours) / lnMax).toFloat()
        val faint = p.text.copy(alpha = 0.25f)
        var lastY = Float.MAX_VALUE
        for ((name, hh) in ageMarks) {
            if (hh > maxH) break
            drawLine(faint, Offset(0f, y(hh)), Offset(w, y(hh)), 1f)
            if (lastY - y(hh) < 12.dp.toPx()) continue
            label(name, w + 4.dp.toPx(), y(hh) + 4.dp.toPx(), p.text)
            lastY = y(hh)
        }
        val n = gaps.size
        val slot = w / n
        val bw = (slot - max(1f, slot * 0.25f)).coerceIn(1f, 10.dp.toPx())
        for ((i, g) in gaps.withIndex()) {
            val c = if (sorted[i + 1].percentage >= limit) p.text else p.warn
            val cx = slot * i + slot / 2
            drawRect(c, Offset(cx - bw / 2, y(g.toDouble() / HOUR)), Size(bw, h - y(g.toDouble() / HOUR)))
        }
        drawLine(faint, Offset(0f, h), Offset(w, h), 1f)
        label("oldest", 0f, size.height - 1.dp.toPx(), p.text)
        label("newest", w, size.height - 1.dp.toPx(), p.text, align = android.graphics.Paint.Align.RIGHT)
    }
}

@Composable
fun PlayeventEditorScreen(m0: Mp3, @Suppress("UNUSED_PARAMETER") close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val lib by g.store.lib.collectAsState()
    val m = lib.byId[m0.id] ?: lib.filesBySong[m0.songId]?.firstOrNull() ?: m0
    var events by remember { mutableStateOf<List<Playevent>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick, lib) { events = g.store.read { g.store.playevents(m.songId) } }
    val now = System.currentTimeMillis()
    val limit = g.settings.playEventLimit
    Column(Modifier.fillMaxSize().padding(4.dp)) {
        SongRow(m, path = if (m.id != 0L) Fmt.fullPathShort(m) else null, now = now)
        Sep()
        Txt("when (tick height = %, red = below the limit; bottom: plays so far)", 12.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        SongTimeline(events, limit, now, Modifier.padding(4.dp))
        Txt("time since the event before", 12.sp, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
        SongGaps(events, limit, Modifier.padding(4.dp))
        Sep()
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(events, key = { it.id }) { e ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Txt(Fmt.dateTime(e.date), 14.sp, modifier = Modifier.weight(1.4f))
                    Txt(Fmt.rel(e.date, now), 14.sp, modifier = Modifier.weight(1f))
                    Txt("${e.percentage}%", 14.sp, if (e.percentage >= limit) pal.text else pal.warn, modifier = Modifier.width(44.dp), align = TextAlign.End)
                    Row {
                        IconBttn(R.drawable.edit, Modifier.width(44.dp), 36.dp, border = false) {
                            g.ui.launch {
                                val t = g.ui.textInput("edit playevent", "percentage", e.percentage.toString()) ?: return@launch
                                val v = t.toIntOrNull()
                                if (v == null) {
                                    g.ui.message("error", "not a valid percentage!"); return@launch
                                }
                                g.store.updatePlayevent(e.id, v.coerceIn(1, 100)); tick++
                            }
                        }
                        IconBttn(R.drawable.bin, Modifier.width(44.dp), 36.dp, border = false) {
                            g.ui.launch {
                                if (g.ui.polar("sure?", "delete playevent ${e.percentage}%, ${Fmt.dateTime(e.date)}?")) {
                                    g.store.deletePlayevent(e.id); tick++
                                }
                            }
                        }
                    }
                }
                Sep()
            }
        }
        Row {
            Bttn("queue", Modifier.weight(1f)) { core.flows.queueSong(m.songId, "from play events") }
            Bttn("add event", Modifier.weight(1f)) {
                g.ui.launch {
                    val r: Pair<Long, Int> = g.ui.screen("addplayevent", dialog = true) { close -> AddPlayeventScreen(close) } ?: return@launch
                    g.store.insertPlayevent(m.artist, m.titleUni, r.first, r.second); tick++
                }
            }
            Bttn("close", Modifier.weight(1f)) { g.ui.closeTop() }
        }
    }
}

// ------------------------------------------------------------------ stats (SPEC §14.15)

private class StatsData(
    val events: List<Ev>,
    val songs: List<EventStats.Song>,
    val highlights: List<EventStats.Highlight>,
    val hist: IntArray,
    val totals: List<Pair<String, String>>,
)

private enum class StatsTab(val label: String) { OVERVIEW("overview"), LATEST("latest"), LIFELINES("lifelines"), CALENDAR("calendar"), CLOCK("clock") }

@Composable
fun StatsScreen() {
    val core = LocalCore.current
    val g = core.g
    val lib by g.store.lib.collectAsState()
    val limit = g.settings.playEventLimit
    var data by remember { mutableStateOf<StatsData?>(null) }
    var tab by remember { mutableStateOf(StatsTab.OVERVIEW) }
    LaunchedEffect(lib.version) {
        val s = g.store
        val events = s.read { s.allEvents() }
        val nSongs = s.read { s.count("Songs") }
        data = withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val songs = EventStats.songs(events, limit)
            val hist = IntArray(101).also { h -> events.forEach { if (it.pct in 0..100) h[it.pct]++ } }
            val plays = events.count { it.pct >= limit }
            StatsData(
                events, songs, EventStats.highlights(songs, now), hist,
                listOf(
                    "folders" to "${lib.folders.size}", "files" to "${lib.files.size}", "songs" to "$nSongs",
                    "artists" to "${lib.files.map { it.artist.lowercase() }.distinct().size}",
                    "genres" to "${lib.files.flatMap { it.genres.map { x -> x.lowercase() } }.distinct().size}",
                    "play events" to "${events.size}", "plays (≥ $limit%)" to "$plays", "skips" to "${events.size - plays}",
                    "songs ever played" to "${songs.size}",
                    "first event" to (events.firstOrNull()?.let { Fmt.rel(it.date, now) } ?: "-"),
                ),
            )
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth()) {
            for (t in StatsTab.entries) Bttn(t.label, Modifier.weight(1f).height(46.dp), gap = 0.dp, bold = t == tab, size = 13.sp) { tab = t }
        }
        val d = data
        if (d == null) {
            Txt("reading play events …", 15.sp, modifier = Modifier.padding(10.dp))
            return@Column
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                StatsTab.OVERVIEW -> Overview(d, lib)
                StatsTab.LATEST -> Latest(d, lib, limit)
                StatsTab.LIFELINES -> Lifelines(d, lib, limit)
                StatsTab.CALENDAR -> Calendar(d, lib, limit)
                StatsTab.CLOCK -> Clock(d, limit)
            }
        }
    }
}

@Composable
private fun Overview(d: StatsData, lib: Lib) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Txt("tap a song: its play events · long press: add it to the queue", 12.sp, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) }
        item {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                for ((k, v) in d.totals) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Txt(k, 15.sp, modifier = Modifier.weight(1f))
                    Txt(v, 15.sp, align = TextAlign.End)
                }
            }
        }
        for (h in d.highlights) {
            item(key = "h-" + h.title) { SectionHeader(h.title) }
            items(h.rows, key = { "h-${h.title}-${it.songId}" }) { r -> StatSongRow(lib, r.songId, null, r.value) }
        }
        item { SectionHeader("% played, all play events") }
        item { Histogram(d.hist) }
    }
}

/** events per percentage; the usually huge 100-% bar is cut so that the rest stays readable */
@Composable
private fun Histogram(hist: IntArray) {
    val p = pal
    Canvas(Modifier.fillMaxWidth().height(180.dp).padding(8.dp)) {
        val h = size.height - 14.dp.toPx()
        val w = size.width
        val rest = (0..99).maxOf { hist[it] }
        val top = max(1, if (hist[100] > rest * 2) (rest * 1.3).toInt() else hist[100].coerceAtLeast(rest))
        val bw = w / 101
        for (i in 0..100) {
            if (hist[i] == 0) continue
            val v = (hist[i].toFloat() / top).coerceAtMost(1f)
            drawRect(p.text, Offset(i * bw, h - h * v), Size(max(1f, bw - 1f), h * v))
        }
        if (hist[100] > top) label("100 %: ${hist[100]} (bar cut)", w - 3 * bw, 10.dp.toPx(), p.text, align = android.graphics.Paint.Align.RIGHT)
        label("highest other: $rest", 0f, 10.dp.toPx(), p.text)
        for (x in 0..100 step 20) label("$x", x * bw, size.height, p.text, align = if (x == 100) android.graphics.Paint.Align.RIGHT else android.graphics.Paint.Align.LEFT)
    }
}

@Composable
private fun Latest(d: StatsData, lib: Lib, limit: Int) {
    val core = LocalCore.current
    var pending by remember { mutableStateOf(core.tracker.pending()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            pending = core.tracker.pending(); now = System.currentTimeMillis()
        }
    }
    val latest = remember(d) { d.events.takeLast(84).reversed() }
    LazyColumn(Modifier.fillMaxSize()) {
        item { SectionHeader("open and set-aside listenings", if (!core.tracker.enabled) "tracking off" else if (pending.isEmpty()) "none" else null) }
        items(pending, key = { "p-${it.song.artist}-${it.song.titleUni}" }) { l ->
            val id = lib.songIdByKey[SongKey.of(l.song.artist, l.song.titleUni)]
            val left = ((l.expiresAt - now) / 60_000).coerceAtLeast(0)
            val what = when {
                l.current -> "current, ${l.heard}% heard"
                l.provisional -> "skip ${l.skipPct}%, ${left}m to undo"
                else -> "set aside ${l.heard}%, ${left}m left"
            }
            if (id != null) StatSongRow(lib, id, null, what, if (l.provisional) pal.warn else pal.text)
            else {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(l.song.artist + " - " + l.song.titleUni, 15.sp, modifier = Modifier.weight(1f))
                    Txt(what, 14.sp)
                }
                Sep()
            }
        }
        item { SectionHeader("latest ${latest.size} play events") }
        latestRows(latest, lib, limit, now)
    }
}

private fun LazyListScope.latestRows(events: List<Ev>, lib: Lib, limit: Int, now: Long) {
    items(events.size) { i ->
        val e = events[i]
        StatSongRow(lib, e.songId, whenStr(e.date, now), "${e.pct}%", if (e.pct >= limit) pal.text else pal.warn)
    }
}

private val shortDate = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")

/** the last week relative ("3d 2h"), older events as their date */
private fun whenStr(t: Long, now: Long) =
    if (now - t < 7 * EventStats.DAY) Fmt.rel(t, now, false) else shortDate.format(java.time.Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()))

/**
 * every song ever played as one thin row, ordered by its first play; each event a dot in the
 * folder colour (below the limit faint). Pinch to zoom, drag to pan, tap to pick a row.
 */
@Composable
private fun Lifelines(d: StatsData, lib: Lib, limit: Int) {
    val core = LocalCore.current
    val p = pal
    class Group(val color: Color, val pts: FloatArray)
    val model = remember(d, lib, p) {
        val order = d.songs.sortedBy { it.first }
        val t0 = d.events.firstOrNull()?.date ?: 0L
        val t1 = max(t0 + 1, System.currentTimeMillis())
        val n = max(1, order.size)
        val groups = HashMap<Pair<Int, Boolean>, ArrayList<Float>>()
        for ((row, s) in order.withIndex()) {
            val c = lib.filesBySong[s.songId]?.firstOrNull()?.color ?: 0
            for (e in s.events) {
                val l = groups.getOrPut(c to (e.pct >= limit)) { ArrayList() }
                l.add(((e.date - t0).toDouble() / (t1 - t0)).toFloat()); l.add((row + 0.5f) / n)
            }
        }
        val gs = groups.map { (k, v) -> Group(if (k.first == 0) p.text else p.folder(k.first), v.toFloatArray()) to k.second }
        Triple(order, t0 to t1, gs.sortedBy { it.second }) // faint (skips) first, plays on top
    }
    val (order, range, groups) = model
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var sel by remember { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize()) {
        val s = order.getOrNull(sel)
        val m = s?.let { songFile(lib, it.songId) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(
                if (s == null) "${order.size} songs by first play, time →. pinch to zoom, tap a row"
                else "${songText(m)} · ${s.count} events ›",
                14.sp, modifier = Modifier.weight(1f).clickable(enabled = m != null) { m?.let { core.flows.editPlayevents(it) } }.padding(8.dp),
            )
            if (s != null) Bttn("queue", size = 13.sp) { core.flows.queueSong(s.songId, "from stats") }
        }
        Canvas(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 4.dp)
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val ns = (scale * zoom).coerceIn(1f, 80f)
                        val o = (off - centroid) * (ns / scale) + centroid + pan
                        scale = ns
                        off = Offset(o.x.coerceIn(size.width * (1 - ns), 0f), o.y.coerceIn(size.height * (1 - ns), 0f))
                    }
                }
                .pointerInput(order) {
                    detectTapGestures { t ->
                        val axis = 16.dp.toPx()
                        val ny = (t.y - off.y) / ((size.height - axis) * scale)
                        sel = (ny * order.size).toInt().takeIf { it in order.indices } ?: -1
                    }
                },
        ) {
            val axis = 16.dp.toPx()
            val w = size.width
            val h = size.height - axis
            fun px(nx: Float) = off.x + nx * w * scale
            fun py(ny: Float) = off.y + ny * h * scale
            clipRect(0f, 0f, w, h) {
                // zoomed out, thousands of rows share a pixel: small, translucent dots show the density
                val rowPx = h * scale / max(1, order.size)
                val dense = rowPx < 1.5f
                val paint = android.graphics.Paint().apply {
                    strokeWidth = (rowPx * 0.9f).coerceIn(1f, 2.5f.dp.toPx()); strokeCap = android.graphics.Paint.Cap.SQUARE; isAntiAlias = false
                }
                for ((gr, play) in groups) {
                    val src = gr.pts
                    val out = FloatArray(src.size)
                    var i = 0
                    while (i < src.size) {
                        out[i] = px(src[i]); out[i + 1] = py(src[i + 1]); i += 2
                    }
                    paint.color = gr.color.copy(alpha = (if (play) 1f else 0.3f) * (if (dense) 0.3f else 1f)).toArgb()
                    drawContext.canvas.nativeCanvas.drawPoints(out, paint)
                }
                // the picked song on top: a line along its row and its events as large dots
                val s = order.getOrNull(sel)
                if (s != null) {
                    val y = py((sel + 0.5f) / order.size)
                    drawLine(p.warn.copy(alpha = 0.6f), Offset(0f, y), Offset(w, y), 1.dp.toPx())
                    val (t0, t1) = range
                    for (e in s.events) {
                        val x = px(((e.date - t0).toDouble() / (t1 - t0)).toFloat())
                        drawCircle(p.bg, 4.dp.toPx(), Offset(x, y))
                        drawCircle(if (e.pct >= limit) p.text else p.warn, 3.dp.toPx(), Offset(x, y))
                    }
                }
            }
            // years along the bottom
            val (t0, t1) = range
            val zone = ZoneId.systemDefault()
            val y0 = EventStats.day(t0, zone).year
            val y1 = EventStats.day(t1, zone).year
            var lastX = -1000f
            for (yr in y0..y1 + 1) {
                val t = LocalDate.of(yr, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
                val x = px(((t - t0).toDouble() / (t1 - t0)).toFloat())
                if (x < 0 || x > w) continue
                drawLine(p.text.copy(alpha = 0.2f), Offset(x, 0f), Offset(x, h), 1f)
                if (x - lastX < 34.dp.toPx()) continue
                label("$yr", x + 2.dp.toPx(), size.height - 3.dp.toPx(), p.text)
                lastX = x
            }
        }
    }
}

/** shades of the text colour for count levels 1…4; 0 = an empty cell */
private fun shade(p: Palette, level: Int): Color = if (level == 0) p.border.copy(alpha = 0.35f) else p.text.copy(alpha = 0.25f + 0.75f * level / 4)

/** a block per year: 53 weeks × 7 days, shade = play events of the day; tap a day to list it */
@Composable
private fun Calendar(d: StatsData, lib: Lib, limit: Int) {
    val p = pal
    val zone = remember { ZoneId.systemDefault() }
    val perDay = remember(d) { EventStats.perDay(d.events, zone) }
    val th = remember(perDay) { EventStats.levels(perDay.values) }
    val years = remember(d) {
        val first = d.events.firstOrNull()?.let { EventStats.day(it.date, zone).year } ?: LocalDate.now().year
        (LocalDate.now().year downTo first).toList()
    }
    var sel by remember { mutableStateOf<LocalDate?>(null) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt("play events per day:  less", 13.sp)
            for (l in 0..4) Box(Modifier.width(12.dp).height(12.dp).background(shade(p, l)))
            Txt("more · tap a day", 13.sp)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(years, key = { it }) { yr ->
                val start = LocalDate.of(yr, 1, 1)
                val lead = start.dayOfWeek.value - 1
                val days = start.lengthOfYear()
                val total = (0 until days).sumOf { perDay[start.plusDays(it.toLong())] ?: 0 }
                Txt("$yr · $total events", 14.sp, bold = true, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
                Canvas(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).aspectRatio(54f / 8.6f).pointerInput(yr) {
                        detectTapGestures { t ->
                            val cell = size.width / 54f
                            val col = (t.x / cell).toInt()
                            val row = ((t.y - cell * 1.6f) / cell).toInt()
                            val i = col * 7 + row - lead
                            sel = if (row in 0..6 && i in 0 until days) start.plusDays(i.toLong()) else null
                        }
                    },
                ) {
                    val cell = size.width / 54f
                    val top = cell * 1.6f
                    val gap = max(1f, cell * 0.12f)
                    for (i in 0 until days) {
                        val day = start.plusDays(i.toLong())
                        val k = i + lead
                        val o = Offset((k / 7) * cell, top + (k % 7) * cell)
                        drawRect(shade(p, EventStats.level(perDay[day] ?: 0, th)), o, Size(cell - gap, cell - gap))
                        if (day == sel) drawRect(p.warn, o, Size(cell - gap, cell - gap), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f.dp.toPx()))
                        if (day.dayOfMonth == 1) label("JFMAMJJASOND"[day.monthValue - 1].toString(), (k / 7) * cell, top - 3.dp.toPx(), p.text, 9f)
                    }
                }
            }
        }
        val s = sel
        if (s != null) {
            val zoneEvents = d.events.filter { EventStats.day(it.date, zone) == s }.reversed()
            Sep()
            SectionHeader("$s · ${zoneEvents.size} events", onClick = { sel = null })
            LazyColumn(Modifier.fillMaxWidth().height(220.dp)) {
                items(zoneEvents.size) { i ->
                    val e = zoneEvents[i]
                    val t = java.time.Instant.ofEpochMilli(e.date).atZone(zone)
                    StatSongRow(lib, e.songId, "%02d:%02d".format(t.hour, t.minute), "${e.pct}%", if (e.pct >= limit) pal.text else pal.warn)
                }
            }
        }
    }
}

/** weekday × hour: when music is heard, and below it how much of it is skipped per hour */
@Composable
private fun Clock(d: StatsData, limit: Int) {
    val p = pal
    val zone = remember { ZoneId.systemDefault() }
    val grid = remember(d) { EventStats.clock(d.events, limit, zone) }
    val ev = grid[0]
    val sk = grid[1]
    val th = remember(grid) { EventStats.levels(ev.flatMap { it.toList() }) }
    val hourEv = IntArray(24) { h -> (0..6).sumOf { ev[it][h] } }
    val hourSk = IntArray(24) { h -> (0..6).sumOf { sk[it][h] } }
    val ratios = (0..23).filter { hourEv[it] > 0 }.map { hourSk[it].toFloat() / hourEv[it] }
    val minRatio = ratios.minOrNull() ?: 0f
    val maxRatio = (ratios.maxOrNull() ?: 0f).coerceAtLeast(minRatio + 0.01f)
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    var info by remember { mutableStateOf("tap a cell") }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Txt("play events by weekday and hour", 15.sp, bold = true)
        val busiest = (0..6).flatMap { dd -> (0..23).map { h -> Triple(dd, h, ev[dd][h]) } }.maxByOrNull { it.third }
        if (busiest != null && busiest.third > 0) Txt("most: ${days[busiest.first]} ${busiest.second}–${busiest.second + 1} h (${busiest.third})", 13.sp)
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(24f / 11.5f).padding(top = 6.dp).pointerInput(grid) {
                detectTapGestures { t ->
                    val left = 30.dp.toPx()
                    val cell = (size.width - left) / 24f
                    val h = ((t.x - left) / cell).toInt()
                    val row = ((t.y - cell) / cell).toInt()
                    info = when {
                        h !in 0..23 -> info
                        row in 0..6 -> "${days[row]} $h–${h + 1} h: ${ev[row][h]} events, ${sk[row][h]} skipped"
                        row == 8 -> "$h–${h + 1} h: ${hourSk[h]} of ${hourEv[h]} skipped"
                        else -> info
                    }
                }
            },
        ) {
            val left = 30.dp.toPx()
            val cell = (size.width - left) / 24f
            val gap = max(1f, cell * 0.1f)
            for (h in 0..23 step 3) label("$h", left + h * cell, cell * 0.75f, p.text)
            for (dd in 0..6) {
                label(days[dd], 0f, cell + dd * cell + cell * 0.75f, p.text)
                for (h in 0..23) drawRect(shade(p, EventStats.level(ev[dd][h], th)), Offset(left + h * cell, cell + dd * cell), Size(cell - gap, cell - gap))
            }
            // skip share per hour, in the warning colour
            label("skip", 0f, cell * 9 + cell * 0.75f, p.text)
            for (h in 0..23) {
                // relative between the lowest and the highest hour, so differences show
                val r = if (hourEv[h] == 0) 0f else ((hourSk[h].toFloat() / hourEv[h] - minRatio) / (maxRatio - minRatio)).coerceIn(0.05f, 1f)
                drawRect(p.border.copy(alpha = 0.6f), Offset(left + h * cell, cell * 9), Size(cell - gap, cell - gap))
                if (r > 0) drawRect(p.warn.copy(alpha = 0.15f + 0.85f * r), Offset(left + h * cell, cell * 9), Size(cell - gap, cell - gap))
            }
        }
        Txt(info, 14.sp, modifier = Modifier.padding(top = 4.dp))
        Txt("skip row: share of the hour's events below the limit, from ${(minRatio * 100).toInt()} % (faint) to ${(maxRatio * 100).toInt()} % (strong)", 12.sp, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
    }
}

