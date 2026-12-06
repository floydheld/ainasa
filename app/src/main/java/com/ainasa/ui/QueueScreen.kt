package com.ainasa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.R
import com.ainasa.domain.Fmt
import com.ainasa.playback.Playa

import kotlinx.coroutines.delay

/** SPEC §14.6 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun QueueScreen(close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val q by core.playa.queue.collectAsState()
    g.store.lib.collectAsState().value
    val selected = remember { mutableStateListOf<Int>() }
    val state = rememberLazyListState()
    var undo by remember { mutableStateOf<Pair<Int, Playa.Entry>?>(null) }
    LaunchedEffect(q.entries.size, q.current) { selected.clear() }
    LaunchedEffect(Unit) {
        // one row above the current entry (headers count as rows)
        val headersBefore = q.entries.take(q.current.coerceAtLeast(0) + 1).zipWithNext().count { (a, b) -> a.origin != b.origin } + 1
        state.scrollToItem((q.current + headersBefore - 1).coerceAtLeast(0))
    }
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(5000); undo = null
        }
    }
    fun files() = if (selected.isEmpty()) listOfNotNull(q.currentEntry?.file) else selected.sorted().mapNotNull { q.entries.getOrNull(it)?.file }

    val short = shortWindow
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state) {
                var last: String? = null
                for ((i, e) in q.entries.withIndex()) {
                    if (e.origin != last) {
                        last = e.origin
                        stickyHeader(key = "h$i") { SectionHeader(e.origin.ifEmpty { " " }, center = true) }
                    }
                    item(key = "e$i:${e.id}") {
                        val dismiss = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismiss.currentValue) {
                            if (dismiss.currentValue != SwipeToDismissBoxValue.Settled) {
                                delay(250)
                                undo = i to e
                                core.playa.removeIndices(listOf(i))
                                dismiss.snapTo(SwipeToDismissBoxValue.Settled)
                            }
                        }
                        SwipeToDismissBox(
                            dismiss,
                            backgroundContent = {
                                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Icon(R.drawable.bin, 32.dp); Icon(R.drawable.bin, 32.dp)
                                }
                            },
                        ) {
                            Box(Modifier.background(p.bg)) {
                                SongRow(
                                    e.file, path = Fmt.fullPathShort(e.file), compact = short, highlight = i == q.current || i in selected,
                                    checked = if (selected.isNotEmpty()) i in selected else null,
                                    onClick = { if (selected.isEmpty()) core.playa.play(i, "queue") else if (i in selected) selected.remove(i) else selected.add(i) },
                                    onLong = { if (i in selected) selected.remove(i) else selected.add(i) },
                                )
                            }
                        }
                        Sep()
                    }
                }
            }
            Sep()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconBttn(R.drawable.bin, Modifier.width(56.dp)) {
                    if (selected.isNotEmpty()) {
                        core.playa.removeIndices(selected.toList()); selected.clear()
                    } else g.ui.launch {
                        if (g.ui.polar("yes?", "remove all songs from playlist?")) core.playa.clearPlaylist()
                    }
                }
                IconBttn(R.drawable.find, Modifier.width(56.dp)) { core.flows.findMenu(files()) }
                IconBttn(R.drawable.edit, Modifier.width(56.dp)) { core.flows.editMenu(files()) }
                IconBttn(R.drawable.share, Modifier.width(56.dp)) { core.flows.shareMenu(files()) }
            }
        }
        val u = undo
        if (u != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp).fillMaxWidth(0.94f).background(p.header).border(hair, p.border).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt("mp3 removed from playlist", 15.sp, modifier = Modifier.weight(1f))
                Bttn("undo") {
                    core.playa.insertAt(u.first, u.second); undo = null
                }
            }
        }
    }
}
