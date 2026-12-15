package com.ainasa.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.R
import com.ainasa.domain.BedState
import com.ainasa.domain.Fmt

import kotlinx.coroutines.delay

/** a 22 sp line with its icon in front (enasa: addDrawableLeft) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoLine(icon: Int, text: String, bold: Boolean = false, color: androidx.compose.ui.graphics.Color = pal.text, lines: Int = 2, onLong: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).combinedClickable(onLongClick = onLong) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 21.dp); Spacer(Modifier.width(7.dp))
        Txt(text, 22.sp, color, bold = bold, maxLines = lines)
    }
}

/**
 * SPEC §14.3a: what the main screen gives up, one step after the other, when the window is short
 * (the Flip's cover screen, split screen). Each step keeps the ones before it.
 */
private data class Fit(
    /** the gaps shrink with the space left (fixed otherwise) */
    val flexGaps: Boolean = false,
    /** song lines 1-4 one line each */
    val oneLine: Boolean = false,
    /** position and remaining time left and right of the seek bar */
    val timesBeside: Boolean = false,
    /** statistics as one line beside a small tracker button; the status icons move into that row */
    val shortStats: Boolean = false,
    val noOrigin: Boolean = false,
    /** no next song's title; songs left and the queue button join the tools row */
    val noNext: Boolean = false,
)

private val FITS = listOf(
    Fit(),
    Fit(flexGaps = true),
    Fit(flexGaps = true, oneLine = true),
    Fit(flexGaps = true, oneLine = true, timesBeside = true),
    Fit(flexGaps = true, oneLine = true, timesBeside = true, shortStats = true),
    Fit(flexGaps = true, oneLine = true, timesBeside = true, shortStats = true, noOrigin = true),
    Fit(flexGaps = true, oneLine = true, timesBeside = true, shortStats = true, noOrigin = true, noNext = true),
)

/** below this the last step is scaled down; smaller still, it scrolls */
private const val MIN_SCALE = 0.7f

/** SPEC §14.3, laid out like enasa's enasa.axml; §14.3a fits it into short windows */
@Composable
fun MainScreen(modifier: Modifier = Modifier) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val q by core.playa.queue.collectAsState()
    val ps by core.playa.playState.collectAsState()
    val tracking by core.trackingOn.collectAsState()
    val bed by core.bedState.collectAsState()
    val output by core.output.collectAsState()
    g.store.lib.collectAsState().value
    val m = q.currentEntry?.file
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pos by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(ps, dragging) {
        while (true) {
            if (!dragging) pos = ps.positionNow().toFloat()
            now = System.currentTimeMillis()
            if (!ps.playing) break
            delay(1000 - (System.currentTimeMillis() % 1000).coerceAtMost(999))
        }
    }
    val dur = (m?.duration ?: 0.0).toFloat().coerceAtLeast(0f)
    fun need(f: () -> Unit) = if (m != null) f() else core.flows.noSong()

    @Composable
    fun statusIcons(box: Dp, icon: Dp) {
        @Composable
        fun status(res: Int) = Box(Modifier.size(box).border(hair, p.border), contentAlignment = Alignment.Center) { Icon(res, icon) }
        when (bed) {
            BedState.LULLABY, BedState.SLEEPING -> status(R.drawable.lullaby)
            BedState.ALARM -> status(R.drawable.alarm)
            else -> {}
        }
        if (output != null) when (core.bt.device(output)?.icon) {
            "speaker" -> status(R.drawable.speaker)
            "headphones" -> status(R.drawable.headphones)
            else -> {}
        }
    }

    @Composable
    fun Tracker(modifier: Modifier, icon: Dp) {
        val tsrc = remember { MutableInteractionSource() }
        val tpressed by tsrc.collectIsPressedAsState()
        Box(
            modifier.fillMaxHeight().border(if (tpressed) 2.dp else hair, p.border)
                .clickable(interactionSource = tsrc, indication = null) { core.playa.setTracking(!tracking) },
            contentAlignment = Alignment.Center,
        ) { Icon(if (tracking) R.drawable.trackaon else R.drawable.trackaoff, icon) }
    }

    @Composable
    fun Stats(modifier: Modifier, content: @Composable () -> Unit) {
        val src = remember { MutableInteractionSource() }
        val pressed by src.collectIsPressedAsState()
        Column(
            modifier.border(if (pressed) 2.dp else hair, p.border)
                .clickable(interactionSource = src, indication = null) { need { core.flows.editPlayevents(m!!) } }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.End,
        ) { content() }
    }

    @Composable
    fun ToolButton(res: Int, modifier: Modifier = Modifier.size(48.dp), onLong: (() -> Unit)? = null, onClick: () -> Unit) =
        IconBttn(res, modifier, iconSize = 32.dp, gap = 0.dp, onLong = onLong, onClick = onClick)

    @Composable
    fun Tools() {
        ToolButton(R.drawable.find) { need { core.flows.findMenu(listOf(m!!)) } }
        Spacer(Modifier.width(15.dp))
        ToolButton(R.drawable.edit, onLong = { if (m != null) core.flows.editAndMove(listOf(m)) }) { need { core.flows.editMenu(listOf(m!!)) } }
        Spacer(Modifier.width(15.dp))
        ToolButton(R.drawable.share) { need { core.flows.shareMenu(listOf(m!!)) } }
    }

    @Composable
    fun Page(f: Fit, scroll: Boolean) {
        val col = Modifier.fillMaxWidth().let { if (scroll) it.verticalScroll(rememberScrollState()) else it.fillMaxHeight() }
        Column(col) {
            @Composable
            fun ColumnScope.gap(dp: Int) = if (f.flexGaps) Spacer(Modifier.weight(dp.toFloat())) else Spacer(Modifier.height(dp.dp))
            val lines = if (f.oneLine) 1 else 2
            gap(12)
            // 1-4: genre (long press: edit genre), artist, title, album (long press: edit and move)
            InfoLine(R.drawable.genre, if (m == null) "" else Fmt.genreMain(m), lines = lines) { need { core.flows.editGenre(listOf(m!!)) } }
            InfoLine(R.drawable.artist, m?.artist ?: "", lines = lines) { if (m != null) core.flows.editAndMove(listOf(m)) }
            InfoLine(R.drawable.title, m?.let { Fmt.trackTitle(it) } ?: "", bold = true, color = m?.let { p.folder(it.color) } ?: p.text, lines = lines) {
                if (m != null) core.flows.editAndMove(listOf(m))
            }
            InfoLine(R.drawable.album, m?.let { Fmt.yearAlbum(it) } ?: "", lines = lines) { if (m != null) core.flows.editAndMove(listOf(m)) }

            // 5: statistics in a bordered box + tracker toggle, centred
            gap(40)
            val pi = m?.playInfo
            if (f.shortStats) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    statusIcons(36.dp, 26.dp)
                    Stats(Modifier.weight(1f).fillMaxHeight()) {
                        Txt(if (pi == null) "" else Fmt.statsLine(pi, now), 15.sp, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
                    }
                    Tracker(Modifier.width(56.dp), 28.dp)
                }
            } else {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.Center) {
                    Stats(Modifier) {
                        Txt(if (pi == null) "" else Fmt.ldStr(pi, now), 17.sp, align = TextAlign.End)
                        Txt(if (pi == null) "" else Fmt.pdStr(pi, now), 17.sp, align = TextAlign.End)
                        Txt(if (pi == null) "" else Fmt.pcStr(pi), 17.sp, align = TextAlign.End)
                    }
                    Tracker(Modifier.width(80.dp), 46.dp)
                }
            }

            // 6: transport, full width
            gap(50)
            Row(Modifier.fillMaxWidth()) {
                IconBttn(R.drawable.prev, Modifier.weight(1f), 48.dp, iconSize = 22.dp, gap = 0.dp) { core.playa.prev("screen") }
                IconBttn(if (ps.playing) R.drawable.pause else R.drawable.play, Modifier.weight(1f), 48.dp, iconSize = 32.dp, gap = 0.dp) {
                    core.playa.playPause("screen")
                }
                IconBttn(R.drawable.next, Modifier.weight(1f), 48.dp, iconSize = 22.dp, gap = 0.dp) { core.playa.next(src = "screen") }
            }

            // 7, 8: time and seek bar
            gap(25)
            val posStr = Fmt.durationStr(pos.toDouble())
            val leftStr = "-" + Fmt.durationStr((dur - pos).toDouble().coerceAtLeast(0.0))
            @Composable
            fun Seek(modifier: Modifier, height: Dp) = ThinSlider(
                pos.coerceIn(0f, dur), dur, modifier, enabled = m != null, height = height,
                onChange = { dragging = true; pos = it; core.playa.seek(it.toDouble()) },
                onDone = { if (dragging) core.playa.seek(pos.toDouble(), "screen"); dragging = false },
            )
            if (f.timesBeside) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt(posStr, 16.sp)
                    Seek(Modifier.weight(1f), 36.dp)
                    Txt(leftStr, 16.sp)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Txt(posStr, 18.sp, modifier = Modifier.weight(1f))
                    Txt(leftStr, 18.sp)
                }
                Seek(Modifier.offset(y = (-6).dp), 40.dp)
            }

            // 9: find, edit (long press: edit and move), share - centred in the room the genre-mix and album
            // buttons leave at the right. Without the next song's line: songs left and the queue button join
            // this row, all buttons share the width (the cover screen has just room for them).
            gap(9)
            if (f.noNext) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val b = Modifier.weight(1f).widthIn(max = 56.dp).height(48.dp)
                    ToolButton(R.drawable.find, b) { need { core.flows.findMenu(listOf(m!!)) } }
                    ToolButton(R.drawable.edit, b, onLong = { if (m != null) core.flows.editAndMove(listOf(m)) }) { need { core.flows.editMenu(listOf(m!!)) } }
                    ToolButton(R.drawable.share, b) { need { core.flows.shareMenu(listOf(m!!)) } }
                    Spacer(Modifier.width(6.dp))
                    ToolButton(R.drawable.genre, b) { core.flows.genreMix() }
                    ToolButton(R.drawable.album, b) { core.flows.openAlbums() }
                    Txt("${q.left}\nleft", 13.sp, modifier = Modifier.weight(0.8f), align = TextAlign.Center, maxLines = 2)
                    ToolButton(R.drawable.playlist, b) { core.flows.openQueue() }
                }
            } else {
                // find, edit, share centred in the room the genre-mix and album buttons leave at the right
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    Tools()
                    Spacer(Modifier.weight(1f))
                    ToolButton(R.drawable.genre) { core.flows.genreMix() }
                    Spacer(Modifier.width(6.dp))
                    ToolButton(R.drawable.album) { core.flows.openAlbums() }
                }
            }

            Spacer(Modifier.weight(1f))
            // 10: status icons (each only while true), left above the origin
            if (!f.shortStats) Row(Modifier.padding(start = 8.dp, bottom = 8.dp)) { statusIcons(48.dp, 32.dp) }
            // 11, 12: origin, songs left + queue button, next song
            if (!f.noOrigin) Txt(q.currentEntry?.origin ?: "", 17.sp, modifier = Modifier.padding(horizontal = 8.dp))
            if (!f.noNext) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Txt(if (q.left > 0) "${q.left} songs left, next:" else "no song to come", 17.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    IconBttn(R.drawable.playlist, Modifier.padding(end = 8.dp).size(48.dp), iconSize = 32.dp, gap = 0.dp) { core.flows.openQueue() }
                }
                val n = q.next?.file
                Txt(if (n == null) "" else Fmt.artistTrackTitle(n), 17.sp, modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp))
            }
            // 13: bottom bar
            gap(10)
            Row(Modifier.fillMaxWidth()) {
                Bttn("mix", Modifier.weight(1f).height(52.dp), gap = 0.dp, onLong = { core.flows.pickAndPlayMix() }) { core.flows.openMixEditor(null) }
                Bttn("artists", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.openPicker(PickKind.ARTIST) }
                Bttn("albums", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.openPicker(PickKind.ALBUM) }
                Bttn("songs", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.openPicker(PickKind.TITLE) }
                Bttn("menu", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.menu() }
            }
        }
    }

    // measure each step at its smallest (gaps 0) and show the first that fits; the last one is scaled down
    // until it fits (measured again, text does not scale exactly), and scrolls if even MIN_SCALE is too large
    SubcomposeLayout(modifier.fillMaxWidth().clipToBounds()) { c ->
        val loose = c.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        fun scaled(scale: Float) = Density(density * scale, fontScale)
        fun height(slot: Any, f: Fit, scale: Float) =
            subcompose(slot) { CompositionLocalProvider(LocalDensity provides scaled(scale)) { Page(f, false) } }
                .maxOfOrNull { it.measure(loose).height } ?: 0
        var fit = FITS.last()
        var scale = 1f
        var scroll = false
        for ((i, f) in FITS.withIndex()) {
            var h = height(i, f, 1f)
            if (h <= c.maxHeight) {
                fit = f; break
            }
            if (i < FITS.lastIndex) continue
            for (n in 0 until 4) {
                scale = (scale * c.maxHeight / h).coerceAtLeast(MIN_SCALE)
                h = height("scaled$n", f, scale)
                if (h <= c.maxHeight || scale == MIN_SCALE) break
            }
            scroll = h > c.maxHeight
        }
        val placeables = subcompose("page") {
            CompositionLocalProvider(LocalDensity provides scaled(scale)) { Page(fit, scroll) }
        }.map { it.measure(c.copy(minHeight = c.maxHeight)) }
        layout(c.maxWidth, c.maxHeight) { placeables.forEach { it.place(0, 0) } }
    }
}
