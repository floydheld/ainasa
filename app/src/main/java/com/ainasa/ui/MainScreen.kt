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
private fun InfoLine(icon: Int, text: String, bold: Boolean = false, color: androidx.compose.ui.graphics.Color = pal.text, onLong: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).combinedClickable(onLongClick = onLong) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 21.dp); Spacer(Modifier.width(7.dp))
        Txt(text, 22.sp, color, bold = bold, maxLines = 2)
    }
}

/** SPEC §14.3, laid out like enasa's enasa.axml */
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

    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(12.dp))
        // 1-4: genre (long press: edit genre), artist, title, album (long press: edit and move)
        InfoLine(R.drawable.genre, if (m == null) "" else Fmt.genreMain(m)) { need { core.flows.editGenre(listOf(m!!)) } }
        InfoLine(R.drawable.artist, m?.artist ?: "") { if (m != null) core.flows.editAndMove(listOf(m)) }
        InfoLine(R.drawable.title, m?.let { Fmt.trackTitle(it) } ?: "", bold = true, color = m?.let { p.folder(it.color) } ?: p.text) {
            if (m != null) core.flows.editAndMove(listOf(m))
        }
        InfoLine(R.drawable.album, m?.let { Fmt.yearAlbum(it) } ?: "") { if (m != null) core.flows.editAndMove(listOf(m)) }

        // 5: statistics in a bordered box + tracker toggle, centred
        Spacer(Modifier.height(40.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.Center) {
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            Column(
                Modifier.border(if (pressed) 2.dp else hair, p.border)
                    .clickable(interactionSource = src, indication = null) { need { core.flows.editPlayevents(m!!) } }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.End,
            ) {
                val pi = m?.playInfo
                Txt(if (pi == null) "" else Fmt.ldStr(pi, now), 17.sp, align = TextAlign.End)
                Txt(if (pi == null) "" else Fmt.pdStr(pi, now), 17.sp, align = TextAlign.End)
                Txt(if (pi == null) "" else Fmt.pcStr(pi), 17.sp, align = TextAlign.End)
            }
            val tsrc = remember { MutableInteractionSource() }
            val tpressed by tsrc.collectIsPressedAsState()
            Box(
                Modifier.width(80.dp).fillMaxHeight().border(if (tpressed) 2.dp else hair, p.border)
                    .clickable(interactionSource = tsrc, indication = null) { core.playa.setTracking(!tracking) },
                contentAlignment = Alignment.Center,
            ) { Icon(if (tracking) R.drawable.trackaon else R.drawable.trackaoff, 46.dp) }
        }

        // 6: transport, full width
        Spacer(Modifier.height(50.dp))
        Row(Modifier.fillMaxWidth()) {
            IconBttn(R.drawable.prev, Modifier.weight(1f), 48.dp, iconSize = 22.dp, gap = 0.dp) { core.playa.prev("screen") }
            IconBttn(if (ps.playing) R.drawable.pause else R.drawable.play, Modifier.weight(1f), 48.dp, iconSize = 32.dp, gap = 0.dp) {
                core.playa.playPause("screen")
            }
            IconBttn(R.drawable.next, Modifier.weight(1f), 48.dp, iconSize = 22.dp, gap = 0.dp) { core.playa.next(src = "screen") }
        }

        // 7, 8: time and seek bar
        Spacer(Modifier.height(25.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Txt(Fmt.durationStr(pos.toDouble()), 18.sp, modifier = Modifier.weight(1f))
            Txt("-" + Fmt.durationStr((dur - pos).toDouble().coerceAtLeast(0.0)), 18.sp)
        }
        ThinSlider(
            pos.coerceIn(0f, dur), dur, Modifier.offset(y = (-6).dp), enabled = m != null, height = 40.dp,
            onChange = { dragging = true; pos = it; core.playa.seek(it.toDouble()) },
            onDone = { if (dragging) core.playa.seek(pos.toDouble(), "screen"); dragging = false },
        )

        // 9: find, edit (long press: edit and move), share - centred on edit; genre mix further right
        Spacer(Modifier.height(9.dp))
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                // the genre-mix button is outside the centred group: balance it with an empty space on the left
                Spacer(Modifier.width(48.dp + 35.dp))
                IconBttn(R.drawable.find, Modifier.size(48.dp), iconSize = 32.dp, gap = 0.dp) { need { core.flows.findMenu(listOf(m!!)) } }
                Spacer(Modifier.width(15.dp))
                IconBttn(R.drawable.edit, Modifier.size(48.dp), iconSize = 32.dp, gap = 0.dp, onLong = { if (m != null) core.flows.editAndMove(listOf(m)) }) {
                    need { core.flows.editMenu(listOf(m!!)) }
                }
                Spacer(Modifier.width(15.dp))
                IconBttn(R.drawable.share, Modifier.size(48.dp), iconSize = 32.dp, gap = 0.dp) { need { core.flows.shareMenu(listOf(m!!)) } }
                Spacer(Modifier.width(35.dp))
                IconBttn(R.drawable.genre, Modifier.size(48.dp), iconSize = 32.dp, gap = 0.dp) { core.flows.genreMix() }
            }
        }

        Spacer(Modifier.weight(1f))
        // 10: status icons (each only while true), left above the origin
        Row(Modifier.padding(start = 8.dp, bottom = 8.dp)) {
            @Composable
            fun status(res: Int) = Box(Modifier.size(48.dp).border(hair, p.border), contentAlignment = Alignment.Center) { Icon(res, 32.dp) }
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
        // 11, 12: origin, songs left + queue button, next song
        Txt(q.currentEntry?.origin ?: "", 17.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Txt(if (q.left > 0) "${q.left} songs left, next:" else "no song to come", 17.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
            IconBttn(R.drawable.playlist, Modifier.padding(end = 8.dp).size(48.dp), iconSize = 32.dp, gap = 0.dp) { core.flows.openQueue() }
        }
        val n = q.next?.file
        Txt(if (n == null) "" else Fmt.artistTrackTitle(n), 17.sp, modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp))
        // 13: bottom bar
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Bttn("mix", Modifier.weight(1f).height(52.dp), gap = 0.dp, onLong = { core.flows.pickAndPlayMix() }) { core.flows.openMixEditor(null) }
            Bttn("artists", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.openPicker(PickKind.ARTIST) }
            Bttn("albums", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.openPicker(PickKind.ALBUM) }
            Bttn("songs", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.openPicker(PickKind.TITLE) }
            Bttn("menu", Modifier.weight(1f).height(52.dp), gap = 0.dp) { core.flows.menu() }
        }
    }
}
