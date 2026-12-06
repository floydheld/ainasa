package com.ainasa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.R
import com.ainasa.domain.Fmt
import com.ainasa.domain.Lib
import com.ainasa.domain.Mp3
import com.ainasa.domain.Queries
import com.ainasa.domain.Selector

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PickKind(val key: String, val word: String, val views: List<String>) {
    GENRE("Genre", "genre", listOf("genres")),
    ARTIST("Artist", "artist", listOf("artists", "artists with full albums", "artists with loose mp3s")),
    ALBUM("Album", "album", listOf("albums", "full albums", "incomplete albums", "compilations")),
    TITLE("Title", "song", listOf("songs (by artist, album)", "songs (by artist)", "songs (by album)", "songs")),
}

const val VIEW_BY_GENRE = "songs (by genre)"

class PickRequest(
    val kind: PickKind,
    val forPlaylist: Boolean,
    val persist: Boolean = true,
    val view: String? = null,
    val drill: Pair<PickKind, Selector>? = null,
    val drillView: String? = null,
    val search: String? = null,
    val folders: List<String>? = null,
)

/** result in selector mode */
class PickResult(val folders: List<String>, val selectors: List<Selector>)

/** one row of the picker */
private class Item(
    val key: String, val selector: Selector, val text: String, val sub: String, val colors: List<Int>,
    val group: String?, val groupSub: String?, val drill: Boolean, val file: Mp3? = null, val groupSelector: Selector? = null,
)

private data class Level(val kind: PickKind, val view: String, val selector: Selector?)

private fun titleGrouping(view: String) = when (view) {
    "songs (by artist, album)" -> true to true
    "songs (by artist)" -> true to false
    "songs (by album)" -> false to true
    else -> false to false
}

private fun s(n: Int, w: String) = if (n == 1) "$n $w" else "$n ${w}s"

private fun compute(lib: Lib, level: Level, folders: List<String>, search: List<String>): List<Item> {
    val sel = level.selector
    return when (level.kind) {
        PickKind.GENRE -> Queries.genres(lib, folders, search).map {
            Item("g:" + it.genre.lowercase(), it.selector, it.label, s(it.fileCount, "song"), it.colors, null, null, true)
        }
        PickKind.ARTIST -> {
            val mode = when (level.view) {
                "artists with full albums" -> Queries.Mode.FULL
                "artists with loose mp3s" -> Queries.Mode.LOOSE
                else -> Queries.Mode.ALL
            }
            Queries.artists(lib, folders, if (search.isEmpty()) mode else Queries.Mode.ALL, search).map {
                Item("a:" + it.artist.lowercase(), it.selector, it.artist, "${s(it.fileCount, "title")} in ${s(it.albumCount, "album")}", it.colors, null, null, true)
            }
        }
        PickKind.ALBUM -> {
            val rows = when {
                search.isNotEmpty() -> Queries.albumsSearch(lib, folders, search)
                sel != null -> Queries.albumsOfArtist(lib, folders, sel.artist!!)
                else -> Queries.albums(
                    lib, folders,
                    when (level.view) {
                        "full albums" -> Queries.AlbumMode.FULL
                        "incomplete albums" -> Queries.AlbumMode.INCOMPLETE
                        "compilations" -> Queries.AlbumMode.COMPILATIONS
                        else -> Queries.AlbumMode.ALL
                    },
                )
            }
            val perArtist = rows.groupBy { it.artist.lowercase() }
            rows.map {
                val g = perArtist[it.artist.lowercase()]!!
                Item(
                    "l:" + it.artist.lowercase() + "|" + it.album.lowercase(), it.selector, it.label, s(it.fileCount, "title"), it.colors,
                    it.artist.ifEmpty { "compilations" }, "${s(g.sumOf { x -> x.fileCount }, "title")} in ${s(g.size, "album")}", true,
                    groupSelector = if (it.artist.isEmpty()) null else Selector.artist(it.artist),
                )
            }
        }
        PickKind.TITLE -> {
            val files: List<Mp3>
            var groupOf: ((Mp3) -> String)? = null
            if (search.isNotEmpty()) files = Queries.titlesSearch(lib, folders, search)
            else if (level.view == VIEW_BY_GENRE && sel != null) {
                files = Queries.titles(lib, folders, true, true, sel)
                groupOf = { sel.text }
            } else {
                val (byArtist, byAlbum) = titleGrouping(level.view)
                files = Queries.titles(lib, folders, byArtist, byAlbum, sel)
                groupOf = when {
                    byArtist && byAlbum -> { m -> m.artist + " - " + m.album.ifEmpty { Fmt.NAMELESS_ALBUM } }
                    byArtist -> { m -> m.artist }
                    byAlbum -> { m -> m.album.ifEmpty { Fmt.NAMELESS_ALBUM } }
                    else -> null
                }
            }
            val counts = if (groupOf != null) files.groupingBy { groupOf(it).lowercase() }.eachCount() else emptyMap()
            files.map { m ->
                val g = groupOf?.invoke(m)
                Item("t:${m.id}", Selector.title(m), Fmt.trackTitle(m), "", listOf(m.color), g, g?.let { s(counts[it.lowercase()] ?: 0, "title") }, false, m)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PickerScreen(req: PickRequest, close: (PickResult?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val st = g.settings
    val lib by g.store.lib.collectAsState()
    val allFolders = lib.folders.map { it.name }
    val scope = rememberCoroutineScope()

    if (lib.folders.isEmpty()) {
        LaunchedEffect(Unit) {
            g.ui.message("error", "set up a folder first")
            close(null)
        }
        return
    }

    val topView = req.view ?: if (req.persist) st.show(req.kind.key, req.kind.views.first()) else req.kind.views.first()
    val levels = remember {
        mutableStateListOf(Level(req.kind, if (topView in req.kind.views) topView else req.kind.views.first(), null)).also { l ->
            req.drill?.let { (k, sel) -> l.add(Level(k, req.drillView ?: k.views.first(), sel)) }
        }
    }
    val level = levels.last()
    var folders by remember {
        mutableStateOf(
            req.folders ?: (if (req.persist) st.folderNames?.mapNotNull { n -> allFolders.firstOrNull { it.equals(n, true) } }?.takeIf { it.isNotEmpty() } else null) ?: allFolders,
        )
    }
    var searchMode by remember { mutableStateOf(req.search != null || (req.persist && st.search(req.kind.key).isNotEmpty())) }
    var search by remember { mutableStateOf(req.search ?: if (req.persist) st.search(req.kind.key) else "") }
    val selected = remember { mutableStateListOf<String>() }
    var items by remember { mutableStateOf<List<Item>>(emptyList()) }
    var computing by remember { mutableStateOf(true) }
    val listState = rememberLazyListState(if (req.persist && levels.size == 1) st.scroll(req.kind.key) else 0)
    var scrollTarget by remember { mutableStateOf<String?>(null) }

    val terms = if (searchMode) Queries.searchTerms(search) else emptyList()
    var lastTerms by remember { mutableStateOf(terms) }
    LaunchedEffect(lib, level, folders, terms) {
        val newSearch = terms != lastTerms
        lastTerms = terms
        computing = true
        items = withContext(Dispatchers.Default) { compute(lib, level, folders, terms) }
        computing = false
        if (newSearch) listState.scrollToItem(0)
        val t = scrollTarget
        if (t != null) {
            scrollTarget = null
            val i = bestMatch(items, t)
            listState.scrollToItem(if (level.kind == PickKind.GENRE) i / 2 else i)
        }
    }

    fun saveScroll() {
        if (req.persist && levels.size == 1) st.setScroll(req.kind.key, listState.firstVisibleItemIndex)
    }

    fun notWhileSelected(): Boolean {
        if (selected.isEmpty()) return false
        g.toast("not allowed because items are selected")
        return true
    }

    fun drill(it: Item) {
        saveScroll()
        selected.clear()
        val sel = it.selector
        val next = when (level.kind) {
            PickKind.GENRE -> Level(PickKind.TITLE, VIEW_BY_GENRE, sel)
            PickKind.ARTIST -> Level(PickKind.ALBUM, "albums", sel)
            PickKind.ALBUM -> Level(PickKind.TITLE, if (sel.artist!!.isEmpty()) "songs (by album)" else "songs (by artist, album)", sel)
            PickKind.TITLE -> return
        }
        levels.add(next)
        scope.launch { listState.scrollToItem(0) }
    }

    fun drillArtist(sel: Selector) {
        saveScroll()
        selected.clear()
        val view = if (Queries.hasAlbums(lib, sel.artist!!)) "songs (by artist, album)" else "songs (by artist)"
        levels.add(Level(PickKind.TITLE, view, sel))
        scope.launch { listState.scrollToItem(0) }
    }

    fun confirm(keys: List<String>) {
        val chosen = items.filter { it.key in keys }
        if (chosen.isEmpty()) return
        saveScroll()
        if (req.persist && levels.size == 1) st.setSearch(req.kind.key, if (searchMode) search else "")
        if (!req.forPlaylist) {
            close(PickResult(folders, chosen.map { it.selector }))
            return
        }
        g.ui.launch {
            val files = if (level.kind == PickKind.TITLE) chosen.mapNotNull { it.file }
            else Queries.filesBySelectors(lib, folders, chosen.map { it.selector })
            val done = core.flows.mp3sForPlaylist(files, "picked by ${level.kind.key}")
            if (done) close(null) else selected.clear()
        }
    }

    fun toggle(key: String) {
        if (key in selected) selected.remove(key) else selected.add(key)
    }

    BackHandler {
        if (levels.size > 1) {
            levels.removeAt(levels.size - 1); selected.clear()
        } else {
            saveScroll()
            if (req.persist) st.setSearch(req.kind.key, if (searchMode) search else "")
            close(null)
        }
    }

    val short = shortWindow
    // the playlist picker's find/edit/share button, in the view or search row (SPEC §14.5)
    @Composable
    fun FindEditShare() {
        if (req.forPlaylist && selected.isEmpty()) IconBttn(R.drawable.find_edit_share, Modifier.width(56.dp)) {
            g.ui.launch { core.flows.thisSongMenu(emptyList()) }
        }
    }
    val twoColumns = level.kind == PickKind.GENRE
    // a genre, artist or album row (or cell, for genres)
    @Composable
    fun Cell(it: Item, modifier: Modifier) {
        val sel = it.key in selected
        val click = { if (selected.isEmpty()) confirm(listOf(it.key)) else toggle(it.key) }
        Row(
            modifier.height(48.dp).background(if (sel) p.current else p.bg)
                .combinedClickable(onLongClick = { toggle(it.key) }, onClick = click).padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                ColorTxt(it.text, it.colors, 19.sp)
                Txt(it.sub, 15.sp, modifier = Modifier.fillMaxWidth(), align = TextAlign.End)
            }
            if (selected.isNotEmpty()) Check(sel) { _ -> toggle(it.key) }
            else if (it.drill) IconBttn(R.drawable.arrow_right, Modifier.width(44.dp), 40.dp, border = false) { drill(it) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        // 1. count line
        val word = level.kind.word
        val count = if (selected.isEmpty()) s(items.size, word) else "${s(items.size, word)}, ${s(selected.size, word)} selected"
        Txt(if (computing && items.isEmpty()) "" else count, 15.sp, modifier = Modifier.fillMaxWidth().padding(4.dp), align = TextAlign.Center)
        Sep()
        // 2. list
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            var lastGroup: String? = null
            for ((i, itm) in items.withIndex()) {
                val it = itm
                val g = it.group
                if (g != null && g != lastGroup && !searchMode) {
                    lastGroup = g
                    val groupKeys = items.drop(i).takeWhile { x -> x.group == g }.map { x -> x.key }
                    stickyHeader(key = "h:" + i + g) {
                        SectionHeader(
                            g, itm.groupSub,
                            onClick = {
                                if (groupKeys.all { k -> k in selected }) selected.removeAll(groupKeys)
                                else groupKeys.forEach { k -> if (k !in selected) selected.add(k) }
                            },
                            trailing = if (itm.groupSelector != null && selected.isEmpty() && level.kind == PickKind.ALBUM) {
                                { IconBttn(R.drawable.arrow_right, Modifier.width(40.dp), 32.dp, border = false) { drillArtist(itm.groupSelector) } }
                            } else null,
                        )
                    }
                }
                if (twoColumns) {
                    // genres two to a row (a b / c d …): half the scrolling (SPEC §14.5)
                    if (i % 2 == 1) continue
                    val right = items.getOrNull(i + 1)
                    item(key = it.key) {
                        Row(Modifier.fillMaxWidth()) {
                            Cell(it, Modifier.weight(1f))
                            Box(Modifier.height(48.dp).width(hair).background(p.border))
                            if (right != null) Cell(right, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                        }
                        Sep()
                    }
                    continue
                }
                item(key = it.key) {
                    if (it.file != null) {
                        val sel = it.key in selected
                        val click = { if (selected.isEmpty()) confirm(listOf(it.key)) else toggle(it.key) }
                        SongRow(it.file, checked = if (selected.isNotEmpty()) sel else null, highlight = sel, onClick = click, onLong = { toggle(it.key) }, compact = short)
                    } else Cell(it, Modifier.fillMaxWidth())
                    Sep()
                }
            }
        }
        Sep()
        // 3. view row / search row
        if (!searchMode) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val label = if (levels.size > 1) "show: " + (level.selector?.text ?: "") else "show: " + level.view
                Bttn(label, Modifier.weight(1f)) {
                    if (notWhileSelected()) return@Bttn
                    if (levels.size > 1) {
                        g.toast("not allowed because inside a ${levels[levels.size - 2].kind.word}"); return@Bttn
                    }
                    g.ui.launch {
                        val views = level.kind.views
                        val i = g.ui.choose("show:", null, views.map { Choice(it) }) ?: return@launch
                        scrollTarget = items.getOrNull(listState.firstVisibleItemIndex * (if (twoColumns) 2 else 1))?.text
                        if (req.persist) st.setShow(level.kind.key, views[i])
                        levels[0] = level.copy(view = views[i])
                    }
                }
                IconBttn(R.drawable.find, Modifier.width(56.dp)) {
                    if (notWhileSelected()) return@IconBttn
                    searchMode = true
                }
                FindEditShare()
            }
        } else {
            val fr = remember { FocusRequester() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    search, { if (selected.isEmpty()) search = it else g.toast("not allowed because items are selected") },
                    Modifier.weight(1f).focusRequester(fr), singleLine = true,
                    placeholder = { Text("type to search", color = p.border) },
                    textStyle = TextStyle(color = p.text, fontSize = 16.sp),
                )
                IconBttn(R.drawable.x, Modifier.width(56.dp)) {
                    if (notWhileSelected()) return@IconBttn
                    search = ""; searchMode = false
                    if (req.persist) st.setSearch(req.kind.key, "")
                }
                FindEditShare()
            }
            LaunchedEffect(Unit) { if (req.search == null) try { fr.requestFocus() } catch (_: Exception) {} }
        }
        // 4. folders
        if (lib.folders.size > 1 && req.folders == null) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                for (f in lib.folders) {
                    val c = p.folder(f.color)
                    Check(f.name in folders, c) { on ->
                        if (notWhileSelected()) return@Check
                        val n = if (on) (folders + f.name).distinct() else folders - f.name
                        if (n.isEmpty()) return@Check
                        folders = allFolders.filter { it in n }
                        if (req.persist) st.setFolderNames(folders)
                    }
                    Txt(f.name, 15.sp, c, modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        // 5. selection bar
        if (selected.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Bttn("unselect", Modifier.weight(1f)) { selected.clear() }
                Bttn("select all", Modifier.weight(1f)) { items.forEach { if (it.key !in selected) selected.add(it.key) } }
                Bttn(if (req.forPlaylist) "play" else "ok", Modifier.weight(1f)) { confirm(selected.toList()) }
                IconBttn(R.drawable.find_edit_share, Modifier.width(56.dp)) {
                    val chosen = items.filter { it.key in selected }
                    g.ui.launch {
                        val files = if (level.kind == PickKind.TITLE) chosen.mapNotNull { it.file } else Queries.filesBySelectors(lib, folders, chosen.map { it.selector })
                        core.flows.thisSongMenu(files)
                    }
                }
            }
        }
        Box(Modifier.height(2.dp))
    }
}

private fun bestMatch(items: List<Item>, target: String): Int {
    var best = 0
    var bestLen = -1
    val t = target.lowercase()
    for ((i, itm) in items.withIndex()) {
                val it = itm
        val s = it.text.lowercase()
        var n = 0
        while (n < s.length && n < t.length && s[n] == t[n]) n++
        if (n > bestLen) {
            best = i; bestLen = n
        }
    }
    return best
}

