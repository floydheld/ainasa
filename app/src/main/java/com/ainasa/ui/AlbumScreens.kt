package com.ainasa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.domain.AlbumStat
import com.ainasa.domain.Albums
import com.ainasa.domain.Ev
import com.ainasa.domain.Fmt
import com.ainasa.domain.Proposal
import com.ainasa.domain.Sorting

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import kotlin.math.roundToInt

private enum class AlbumTab(val label: String) { PROPOSALS("proposals"), RANKING("ranking") }

/** what the album screen works on, read again when the library or the play events change */
private class AlbumData(val events: List<Ev>, val albums: List<AlbumStat>)

/**
 * SPEC §14.21: the album button. One album is chosen and played; the albums are proposed by mood,
 * time and popularity, or ranked like the songs of a mix.
 */
@Composable
fun AlbumScreen(close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val st = g.settings
    val lib by g.store.lib.collectAsState()
    val q by core.playa.queue.collectAsState()
    val current = q.currentEntry?.file
    val limit = st.playEventLimit
    val allFolders = lib.folders.map { it.name }

    var tab by remember { mutableStateOf(AlbumTab.entries.firstOrNull { it.label == st.albumTab } ?: AlbumTab.PROPOSALS) }
    var folders by remember {
        mutableStateOf(
            st.albumFolders?.mapNotNull { n -> allFolders.firstOrNull { it.equals(n, true) } }?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(g.primaryFolder?.name).ifEmpty { allFolders },
        )
    }
    var data by remember { mutableStateOf<AlbumData?>(null) }
    var sorting by remember { mutableStateOf(st.albumSorting) }
    var mood by remember { mutableStateOf<List<String>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    val randoms = remember { HashMap<String, Double>() }
    var proposals by remember { mutableStateOf<List<Proposal>?>(null) }
    var ranked by remember { mutableStateOf<List<Albums.Ranked>?>(null) }
    var rankings by remember { mutableStateOf<List<Pair<String, Sorting>>>(emptyList()) }
    LaunchedEffect(Unit) { rankings = g.store.read { g.store.genreMixes() } }

    BackHandler { close(null) }

    LaunchedEffect(lib.version, folders) {
        val s = g.store
        val events = s.read { s.allEvents() }
        data = withContext(Dispatchers.Default) { AlbumData(events, Albums.build(lib, folders, events, limit)) }
    }
    LaunchedEffect(data, page, current?.id) {
        val d = data ?: return@LaunchedEffect
        proposals = withContext(Dispatchers.Default) {
            Albums.proposals(d.albums, d.events, lib, limit, System.currentTimeMillis(), ZoneId.systemDefault(), current, page)
        }
    }
    LaunchedEffect(data, sorting, mood) {
        val d = data ?: return@LaunchedEffect
        ranked = withContext(Dispatchers.Default) {
            val cands = if (mood.isEmpty()) d.albums else d.albums.filter { Albums.moodShare(it, mood) >= Albums.MOOD_SHARE }
            synchronized(randoms) { Albums.rank(cands, sorting) { a -> randoms.getOrPut(a.key) { Math.random() } } }
        }
    }

    fun play(a: AlbumStat) = g.ui.launch {
        if (core.flows.mp3sForPlaylist(a.files, a.origin)) close(null)
    }

    fun details(a: AlbumStat) = g.ui.launch {
        val c = listOf(Choice("play the album"), Choice("show its songs"), Choice("find, edit, share"))
        when (g.ui.choose(a.title, Albums.details(a, System.currentTimeMillis()), c, a.files)) {
            0 -> play(a)
            1 -> core.flows.openLink(a.selector)
            2 -> core.flows.thisSongMenu(a.files)
        }
    }

    val short = shortWindow
    val now = System.currentTimeMillis()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth()) {
            for (t in AlbumTab.entries) Bttn(t.label, Modifier.weight(1f).height(46.dp), gap = 0.dp, bold = t == tab, size = 14.sp) {
                tab = t; st.set(com.ainasa.data.Settings.K.AlbumTab, t.label)
            }
        }
        val d = data
        if (d == null) {
            Txt("reading play events …", 15.sp, modifier = Modifier.padding(10.dp))
            Box(Modifier.weight(1f))
        } else if (d.albums.isEmpty()) {
            Txt(
                "no full albums in ${folders.joinToString(", ")}\n(an album counts with more than 4 songs, at least half of its tracks; loose songs are left out)",
                15.sp, maxLines = 4, modifier = Modifier.padding(10.dp),
            )
            Box(Modifier.weight(1f))
        } else when (tab) {
            AlbumTab.PROPOSALS -> {
                val ps = proposals.orEmpty()
                val state = rememberLazyListState()
                LaunchedEffect(page) { state.scrollToItem(0) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state) {
                    item { Txt("tap: play the album · long press: its figures and songs", 12.sp, modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 2.dp)) }
                    for (pr in ps) {
                        item(key = "h-" + pr.title) { SectionHeader(pr.title, pr.note) }
                        items(pr.items, key = { "p-${pr.title}-${it.first.key}" }) { (a, why) ->
                            AlbumRow(a, now, why, short, onClick = { play(a) }, onLong = { details(a) })
                            Sep()
                        }
                    }
                    if (proposals != null && ps.isEmpty()) item { Txt("nothing to propose yet", 15.sp, modifier = Modifier.padding(10.dp)) }
                }
                Sep()
                Row {
                    Txt("${d.albums.size} full albums", 14.sp, modifier = Modifier.weight(1f).align(Alignment.CenterVertically).padding(start = 8.dp))
                    Bttn("other proposals", Modifier.weight(1f)) { page++ }
                }
            }
            AlbumTab.RANKING -> {
                val rs = ranked.orEmpty()
                val state = rememberLazyListState()
                LaunchedEffect(sorting, mood) { state.scrollToItem(0) }
                val countText = (if (rs.size == 1) "1 full album" else "${rs.size} full albums") + if (mood.isEmpty()) "" else " for the mood"
                Txt(countText, 15.sp, modifier = Modifier.fillMaxWidth().padding(4.dp), align = TextAlign.Center)
                Sep()
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state) {
                    items(rs, key = { it.album.key }) { r ->
                        val a = r.album
                        val why = if (mood.isEmpty()) null else "mood ${(Albums.moodShare(a, mood) * 100).roundToInt()}%: ${a.topGenres().joinToString(" ") { "[$it]" }}"
                        AlbumRow(a, now, why, short, onClick = { play(a) }, onLong = { details(a) })
                        Sep()
                    }
                }
                Sep()
                Row {
                    val preset = rankings.firstOrNull { it.second == sorting }?.first ?: "own"
                    Bttn("ranking: $preset", Modifier.weight(1f)) {
                        g.ui.launch {
                            val i = g.ui.choose("ranking", null, rankings.map { Choice(it.first) }) ?: return@launch
                            sorting = rankings[i].second; st.setAlbumSorting(sorting)
                            synchronized(randoms) { randoms.clear() }
                        }
                    }
                    Bttn(if (mood.isEmpty()) "mood" else "mood: " + mood.joinToString(" ") { "[$it]" }, Modifier.weight(1f)) {
                        g.ui.launch {
                            if (mood.isNotEmpty() && g.ui.polar("mood", "forget the mood ${mood.joinToString(" ") { "[$it]" }}?", "forget", "choose another")) {
                                mood = emptyList(); return@launch
                            }
                            val prim = g.primaryFolder ?: return@launch
                            val r = core.flows.pick(PickRequest(PickKind.GENRE, forPlaylist = false, persist = false, folders = listOf(prim.name))) ?: return@launch
                            mood = r.selectors.mapNotNull { it.genre }.filter { it.isNotEmpty() }
                        }
                    }
                }
                SortButtons(sorting) { sorting = it; st.setAlbumSorting(it) }
            }
        }
        // folders: the primary folder unless chosen otherwise
        if (lib.folders.size > 1) {
            val p = pal
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                for (f in lib.folders) {
                    val c = p.folder(f.color)
                    Check(f.name in folders, c) { on ->
                        val n = if (on) (folders + f.name).distinct() else folders - f.name
                        if (n.isEmpty()) return@Check
                        folders = allFolders.filter { it in n }
                        st.setAlbumFolders(folders)
                    }
                    Txt(f.name, 15.sp, c, modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        Box(Modifier.height(2.dp))
    }
}

/** the five sort buttons of the mix editor (SPEC §14.7 item 7) */
@Composable
fun SortButtons(so: Sorting, onChange: (Sorting) -> Unit) {
    fun cyc(v: Int) = when (v) { 0 -> 1; 1 -> -1; else -> 0 }
    fun arrow(v: Int) = when (v) { 1 -> " ↑"; -1 -> " ↓"; else -> "" }
    Row(Modifier.height(IntrinsicSize.Min)) {
        Bttn("load\ndate" + arrow(so.sortByLoadDate), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { onChange(so.copy(sortByLoadDate = cyc(so.sortByLoadDate))) }
        Bttn("play\ndate" + arrow(so.sortByPlayDate), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { onChange(so.copy(sortByPlayDate = cyc(so.sortByPlayDate))) }
        Bttn("play\ncount" + arrow(so.sortByPlayCount), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { onChange(so.copy(sortByPlayCount = cyc(so.sortByPlayCount))) }
        Bttn("esteem" + arrow(so.sortByEsteem), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) { onChange(so.copy(sortByEsteem = cyc(so.sortByEsteem))) }
        val r = so.sortRandomly
        Bttn("random" + (if (r >= 0.4) " ↑" else if (r > 0.0) " ↓" else ""), Modifier.weight(1f).fillMaxHeight(), size = 13.sp) {
            onChange(so.copy(sortRandomly = if (r == 0.0) 0.2 else if (r < 0.3) 0.4 else 0.0))
        }
    }
}

/**
 * an album as a song row shows a song (SPEC §14.5): genres, artist, year and album (bold, folder
 * colours), how much of it was heard; at the right its length and the four figures it is sorted by.
 * [why] is the reason it is proposed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumRow(
    a: AlbumStat, now: Long, why: String?, compact: Boolean,
    onClick: () -> Unit, onLong: () -> Unit,
) {
    val genres = a.topGenres()
    val albumText = Fmt.yearAlbum(0, a.row.album).let { if (a.row.yearText.isEmpty()) it else "${a.row.yearText}  $it" }
    Column(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onLong, onClick = onClick).padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        if (compact) {
            Row {
                Txt(a.artistText, 15.sp, modifier = Modifier.weight(1f))
                Txt(if (a.played) "${a.heard}/${a.songs}  ${a.esteem}%" else "${a.songs} songs", 15.sp, modifier = Modifier.padding(start = 10.dp))
            }
            ColorTxt(albumText, a.row.colors, 15.sp, bold = true)
        } else Row {
            Column(Modifier.weight(1f)) {
                Txt(if (genres.isEmpty()) Fmt.NO_GENRE else "[ " + genres.joinToString("  ") + " ]", 15.sp)
                Txt(a.artistText, 15.sp)
                ColorTxt(albumText, a.row.colors, 15.sp, bold = true)
                Txt(if (!a.played) "${a.songs} songs" else "heard ${a.heard} of ${a.songs} songs" + if (a.listens.isEmpty()) "" else ", ${a.listens.size}x as album", 15.sp)
            }
            Column(Modifier.padding(start = 10.dp).widthIn(max = 180.dp), horizontalAlignment = Alignment.End) {
                Txt("${(a.duration / 60).roundToInt()} min", 15.sp, align = TextAlign.End)
                Txt(if (!a.played) "never played" else "loaded " + Fmt.rel(a.loadDate, now), 15.sp, align = TextAlign.End)
                Txt(if (a.playDate == 0L) "" else "played " + Fmt.rel(a.playDate, now), 15.sp, align = TextAlign.End)
                Txt(if (!a.played) "" else "%.1fx  %d%%".format(java.util.Locale.ROOT, a.perSong, a.esteem), 15.sp, align = TextAlign.End)
            }
        }
        if (why != null) Txt(why, 13.sp, maxLines = 2, weight = androidx.compose.ui.text.font.FontWeight.Normal)
    }
}
