package com.ainasa.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

import com.ainasa.R
import com.ainasa.domain.Fmt
import com.ainasa.domain.InSync
import com.ainasa.domain.Mp3

import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.max

// ------------------------------------------------------------------ comparer (SPEC §14.12)

@Composable
fun ComparerScreen(files0: List<Mp3>, close: (Boolean?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val lib by g.store.lib.collectAsState()
    val files = files0.mapNotNull { lib.byId[it.id] }
    var cur by remember { mutableIntStateOf(0) }
    var pos by remember { mutableFloatStateOf(0f) }
    val player = remember {
        ExoPlayer.Builder(g.ctx).build().apply {
            setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true,
            )
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }
    var loadedId by remember { mutableLongStateOf(0L) }
    DisposableEffect(Unit) {
        core.playa.beginBlock(null)
        onDispose {
            player.release()
            core.playa.endBlock()
        }
    }
    fun load(i: Int, at: Long) {
        val m = files.getOrNull(i) ?: return
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(m.fullPath))), at)
        player.prepare()
        player.play()
        loadedId = m.id
        cur = i
    }
    LaunchedEffect(files.size) {
        if (files.size < 2) {
            close(true); return@LaunchedEffect
        }
        if (cur >= files.size) cur = 0
        if (files.getOrNull(cur)?.id != loadedId) load(cur, 0)
    }
    LaunchedEffect(Unit) {
        while (true) {
            pos = player.currentPosition / 1000f
            delay(250)
        }
    }
    val m = files.getOrNull(cur) ?: return
    val dur = max(1f, m.duration.toFloat())

    Column(Modifier.fillMaxSize().padding(4.dp)) {
        for (f in files) {
            val size = File(f.fullPath).length()
            val mb = size / 1048576.0
            val kbit = if (f.duration > 0) size * 8 / f.duration / 1000 else 0.0
            Txt("%s  %.2fMb  %.2fkbit/s".format(Fmt.durationStr(f.duration), mb, kbit), 14.sp)
        }
        if (files.size == 2) Txt("differences: " + InSync.diff(files[0], files[1]).joinToString(", "), 14.sp, maxLines = 3)
        Sep()
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(files.size) { i ->
                val f = files[i]
                Box(Modifier.clickable {
                    if (i == cur) {
                        if (!player.isPlaying) load(i, 0)
                    } else load(i, player.currentPosition)
                }) {
                    SongRow(f, path = Fmt.fullPathShort(f), highlight = i == cur)
                }
                Sep()
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(Fmt.durationStr(pos.toDouble()), 15.sp, modifier = Modifier.width(52.dp))
            ThinSlider(pos.coerceIn(0f, dur), dur, Modifier.weight(1f), onChange = { pos = it; player.seekTo((it * 1000).toLong()) })
            Txt("-" + Fmt.durationStr((dur - pos).toDouble().coerceAtLeast(0.0)), 15.sp, modifier = Modifier.width(56.dp), align = TextAlign.End)
        }
        Row {
            IconBttn(R.drawable.rew, Modifier.weight(1f)) {
                val t = player.currentPosition / 1000.0
                val to = when {
                    t <= 1 -> m.duration - 20
                    t < 20 -> 0.0
                    else -> t - 20
                }
                player.seekTo((to.coerceAtLeast(0.0) * 1000).toLong())
            }
            IconBttn(R.drawable.edit, Modifier.weight(1f)) { core.flows.editMenu(listOf(m)) }
            IconBttn(R.drawable.fforw, Modifier.weight(1f)) {
                val t = player.currentPosition / 1000.0
                player.seekTo(if (t > m.duration - 20) 0 else ((t + 20) * 1000).toLong())
            }
        }
        Bttn("delete audio file", Modifier.fillMaxWidth()) {
            g.ui.launch {
                player.pause()
                core.flows.deleteS(listOf(m))
            }
        }
        if (files.size == 2) Bttn("keep this and delete other", Modifier.fillMaxWidth()) {
            g.ui.launch {
                player.stop()
                if (core.flows.keepAndDeleteOther(m, files[1 - cur])) close(true)
            }
        }
        Bttn("approve", Modifier.fillMaxWidth()) {
            g.ui.launch {
                g.store.approveDuplicates(files.map { it.id })
                close(true)
            }
        }
    }
}

/** SPEC §14.14 "add": date and time (default now) and percentage (default 100) */
@Composable
fun AddPlayeventScreen(close: (Pair<Long, Int>?) -> Unit) {
    var t by remember { mutableStateOf(java.time.LocalDateTime.now().withSecond(0).withNano(0)) }
    var pct by remember { mutableIntStateOf(100) }
    fun set(n: java.time.LocalDateTime) {
        t = if (n.isAfter(java.time.LocalDateTime.now())) java.time.LocalDateTime.now().withSecond(0).withNano(0) else n
    }
    @Composable
    fun row(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(label, 17.sp, modifier = Modifier.weight(1f))
            RepeatBttn(R.drawable.minus, true, minus)
            Txt(value, 22.sp, modifier = Modifier.width(150.dp), align = TextAlign.Center)
            RepeatBttn(R.drawable.plus, true, plus)
        }
    }
    Column(Modifier.fillMaxSize().padding(10.dp)) {
        Txt("add playevent", 20.sp)
        row("date", "%04d-%02d-%02d".format(t.year, t.monthValue, t.dayOfMonth), { set(t.minusDays(1)) }, { set(t.plusDays(1)) })
        row("hour", "%02d".format(t.hour), { set(t.minusHours(1)) }, { set(t.plusHours(1)) })
        row("minute", "%02d".format(t.minute), { set(t.minusMinutes(1)) }, { set(t.plusMinutes(1)) })
        row("percentage", "$pct%", { pct = (pct - 1).coerceAtLeast(1) }, { pct = (pct + 1).coerceAtMost(100) })
        Box(Modifier.weight(1f))
        Row {
            Bttn("cancel", Modifier.weight(1f)) { close(null) }
            Bttn("ok", Modifier.weight(1f)) { close(t.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() to pct) }
        }
    }
}
