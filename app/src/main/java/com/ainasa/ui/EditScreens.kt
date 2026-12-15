package com.ainasa.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.R
import com.ainasa.domain.Fmt
import com.ainasa.domain.InSync
import com.ainasa.domain.Mp3
import com.ainasa.domain.Queries
import com.ainasa.domain.Titles


// ------------------------------------------------------------------ tag editor (SPEC §14.10)

private class Field(val original: String) {
    var text by mutableStateOf(original)
    val changed get() = text != original
}

@Composable
fun TagEditorScreen(files0: List<Mp3>, close: (List<Mp3>?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val lib by g.store.lib.collectAsState()
    var files by remember { mutableStateOf(files0) }
    // SPEC §14.10: whenever the editor comes back to the foreground, tag and database are compared again
    var automatagRunning by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val currentFiles by androidx.compose.runtime.rememberUpdatedState(files)
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        var stopped = false
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP) stopped = true
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_START && stopped) {
                stopped = false
                if (!automatagRunning) g.ui.launch {
                    val f = core.flows.ensureInSync(currentFiles)
                    if (f == null) close(null) else files = f
                }
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    fun common(sel: (Mp3) -> String) = files.map(sel).distinct().singleOrNull() ?: ""
    val commonGenres = files.map { it.genres.map { g -> g.lowercase() }.toSet() }.distinct().singleOrNull()?.let { files[0].genres }
    var genres by remember(files) { mutableStateOf(commonGenres ?: emptyList()) }
    var genresChanged by remember(files) { mutableStateOf(false) }
    val artist = remember(files) { Field(common { it.artist }) }
    val title = remember(files) { Field(common { it.title }) }
    val album = remember(files) { Field(common { it.album }) }
    val track = remember(files) { Field(common { if (it.track == 0) "" else it.track.toString() }) }
    val year = remember(files) { Field(common { if (it.year == 0) "" else it.year.toString() }) }

    fun edited(): List<Mp3> = files.map { m ->
        var x = m
        if (genresChanged) x = x.copy(genres = genres)
        if (artist.changed) x = x.copy(artist = artist.text.trim())
        if (title.changed) x = x.withTitle(title.text)
        if (album.changed) x = x.copy(album = album.text.trim())
        if (track.changed) x = x.copy(track = track.text.trim().toIntOrNull() ?: 0)
        if (year.changed) x = x.copy(year = year.text.trim().toIntOrNull() ?: 0)
        x
    }

    val e = edited()
    val ids = files.map { it.id }.toSet()
    val clash = e.sumOf { x -> lib.files.count { it.id !in ids && InSync.sameIdentity(it, x) } }
    val equalPairs = e.size > 1 && e.map { listOf(it.artist.lowercase(), it.album.lowercase(), it.titleUni.lowercase(), it.titleFix.lowercase()) }.distinct().size < e.size
    val message = when {
        clash > 0 -> "song already in database ($clash time(s)).\nin order to save the tag you have to change either artist, album or title"
        artist.changed && artist.text.contains(';') -> "no semicolons (;) in artist"
        title.changed && Titles.split(title.text).first.contains(';') -> "no semicolons (;) in title"
        else -> ""
    }
    LaunchedEffect(equalPairs) {
        if (equalPairs) {
            g.ui.message("can't make them equal", "you edited them to have the same artist, album and title and we can't have that in the database!\nplease start over")
            for (f in listOf(artist, title, album, track, year)) f.text = f.original
            genres = commonGenres ?: emptyList(); genresChanged = false
        }
    }
    val artists = remember(lib) { Queries.allArtists(lib) }
    val albums = remember(lib) { Queries.allAlbums(lib) }

    @Composable
    fun row(icon: Int, f: Field, numeric: Boolean = false, suggestions: List<String> = emptyList(), modifier: Modifier = Modifier) {
        Column(modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, 28.dp)
                OutlinedTextField(
                    f.text, { f.text = it }, Modifier.weight(1f).padding(horizontal = 4.dp), singleLine = true,
                    textStyle = TextStyle(color = p.text, fontSize = 17.sp),
                    keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
                )
                IconBttn(R.drawable.reset, Modifier.width(44.dp), 40.dp, border = false) { f.text = f.original }
            }
            if (f.changed && f.text.length >= 2 && suggestions.isNotEmpty()) {
                val hits = suggestions.filter { it.startsWith(f.text, true) && !it.equals(f.text, true) }.take(4)
                for (h in hits) Txt(h, 15.sp, modifier = Modifier.fillMaxWidth().clickable { f.text = h }.padding(start = 40.dp, top = 4.dp, bottom = 4.dp))
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(6.dp)) {
        if (files.size > 1) Txt("${files.size} files", 15.sp, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(R.drawable.genre, 28.dp)
                Bttn(if (genres.isEmpty()) Fmt.NO_GENRE else "[ " + Fmt.genresJoined(genres) + " ]", Modifier.weight(1f)) {
                    g.ui.launch {
                        val g = core.flows.chooseGenres(edited()) ?: return@launch
                        genres = g
                        genresChanged = commonGenres == null || !(InSync.sameGenres(g, commonGenres) && g == commonGenres)
                    }
                }
                IconBttn(R.drawable.reset, Modifier.width(44.dp), 40.dp, border = false) { genres = commonGenres ?: emptyList(); genresChanged = false }
            }
            row(R.drawable.artist, artist, suggestions = artists)
            row(R.drawable.title, title)
            row(R.drawable.album, album, suggestions = albums)
            Row {
                row(R.drawable.track, track, numeric = true, modifier = Modifier.weight(1f))
                row(R.drawable.year, year, numeric = true, modifier = Modifier.weight(1f))
            }
            if (files.size == 1) Txt(Fmt.fullPathShort(files[0]), 13.sp, maxLines = 3, modifier = Modifier.padding(6.dp))
            Txt(message, 15.sp, p.warn, maxLines = 4, modifier = Modifier.padding(6.dp))
        }
        Row {
            Bttn("cancel", Modifier.weight(1f)) { close(null) }
            if (remember { core.flows.automatagInstalled() }) Bttn("automatag", Modifier.weight(1f)) {
                g.ui.launch {
                    automatagRunning = true
                    try {
                        core.flows.automatag(files)
                    } finally {
                        automatagRunning = false
                    }
                    val f = core.flows.ensureInSync(files)
                    if (f == null) close(null) else files = f
                }
            }
            val anyChange = genresChanged || listOf(artist, title, album, track, year).any { it.changed }
            Bttn("ok", Modifier.weight(1f), enabled = message.isEmpty()) {
                if (!anyChange) close(emptyList()) else close(e.filterIndexed { i, x -> x != files[i] })
            }
        }
    }
}

// ------------------------------------------------------------------ conflict resolver (SPEC §14.11)

@Composable
fun ConflictResolverScreen(a: Mp3, b: Mp3, nameA: String, nameB: String, close: (Mp3?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val lib by g.store.lib.collectAsState()
    val fields = remember {
        InSync.diff(a, b).map { if (it == "titleUni" || it == "titleFix") "title" else it }.distinct()
    }
    val choice = remember { mutableStateListOf<Int?>().apply { repeat(fields.size) { add(null) } } }
    fun value(m: Mp3, f: String) = when (f) {
        "genre" -> Fmt.genreWP(m)
        "artist" -> m.artist
        "track" -> m.track.toString()
        "title" -> m.title
        "year" -> m.year.toString()
        else -> m.album
    }
    fun icon(f: String) = when (f) {
        "genre" -> R.drawable.genre
        "artist" -> R.drawable.artist
        "track" -> R.drawable.track
        "title" -> R.drawable.title
        "year" -> R.drawable.year
        else -> R.drawable.album
    }
    fun build(): Mp3 {
        var m = a
        for ((i, f) in fields.withIndex()) {
            val src = if (choice[i] == 1) b else a
            m = when (f) {
                "genre" -> m.copy(genres = src.genres)
                "artist" -> m.copy(artist = src.artist)
                "track" -> m.copy(track = src.track)
                "title" -> m.copy(titleUni = src.titleUni, titleFix = src.titleFix)
                "year" -> m.copy(year = src.year)
                else -> m.copy(album = src.album)
            }
        }
        return m
    }
    val decided = choice.all { it != null }
    val result = build()
    val collides = decided && lib.files.any { it.id != a.id && it.id != b.id && InSync.sameIdentity(it, result) }
    val msg = when {
        !decided -> "sort this out"
        collides -> "song already in database\nin order to save the tag you have to change either artist, album or title"
        else -> "ok now?"
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(0.94f).border(hair, p.border).padding(8.dp)) {
            Txt(msg, 18.sp, if (collides) p.warn else p.text, maxLines = 3, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt(nameA, 15.sp, bold = true, modifier = Modifier.weight(1f))
                Txt(nameB, 15.sp, bold = true, align = TextAlign.End, modifier = Modifier.weight(1f))
            }
            for ((i, f) in fields.withIndex()) {
                Sep()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon(f), 24.dp)
                    Row(Modifier.weight(1f).clickable { choice[i] = 0 }.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Check(choice[i] == 0) { choice[i] = 0 }
                        Txt(value(a, f), 15.sp, bold = choice[i] == 0)
                    }
                    Row(Modifier.weight(1f).clickable { choice[i] = 1 }.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Txt(value(b, f), 15.sp, bold = choice[i] == 1, align = TextAlign.End, modifier = Modifier.weight(1f))
                        Check(choice[i] == 1) { choice[i] = 1 }
                    }
                }
            }
            Sep()
            Txt(Fmt.fullPathShort(a), 12.sp, maxLines = 3)
            Row {
                Bttn("select", Modifier.weight(1f)) { for (i in fields.indices) choice[i] = 0 }
                if (decided && !collides) Bttn("ok", Modifier.weight(1f)) { close(result) } else Spacer(Modifier.weight(1f))
                Bttn("select", Modifier.weight(1f)) { for (i in fields.indices) choice[i] = 1 }
            }
            Bttn("skip", Modifier.fillMaxWidth()) { close(null) }
        }
    }
}

// ------------------------------------------------------------------ genre chooser (SPEC §14.13)

@Composable
fun GenreChooserScreen(files: List<Mp3>, close: (List<String>?) -> Unit, preset: List<String>? = null) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val lib by g.store.lib.collectAsState()
    val initial = preset ?: files.map { it.genres.map { g -> g.lowercase() }.toSet() }.distinct().singleOrNull()?.let { files[0].genres } ?: emptyList()
    val chosen = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    val prim = g.primaryFolder
    val all = remember(lib) { Queries.genres(lib, listOfNotNull(prim?.name).ifEmpty { lib.folders.map { it.name } }).filter { it.genre.isNotEmpty() } }
    val shown = all.filter { g -> chosen.none { it.equals(g.genre, true) } }
    val listState = rememberLazyListState(g.settings.scroll("GenreEdita"))
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { g.settings.setScroll("GenreEdita", it) }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
            for (m in files.take(50)) {
                SongRow(m.copy(genres = chosen.toList())); Sep()
            }
        }
        Sep()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            items(shown, key = { it.genre.lowercase() }) { g ->
                Row(Modifier.fillMaxWidth().clickable { chosen.add(g.genre) }.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ColorTxt(g.genre, g.colors, 19.sp, modifier = Modifier.weight(1f).padding(end = 10.dp))
                    Txt(if (g.fileCount == 1) "1 song" else "${g.fileCount} songs", 15.sp)
                }
                Sep()
            }
        }
        Sep()
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("[ ", 26.sp)
            for (g in chosen.toList()) Txt("$g ", 26.sp, modifier = Modifier.clickable { chosen.remove(g) })
            Txt("]", 26.sp)
        }
        Row {
            Bttn("type a genre", Modifier.weight(1f)) {
                g.ui.launch {
                    val t = g.ui.textInput("genre", "enter a genre", "") ?: return@launch
                    for (g in Fmt.splitGenres(t)) if (chosen.none { it.equals(g, true) }) chosen.add(all.firstOrNull { it.genre.equals(g, true) }?.genre ?: g)
                }
            }
            Bttn("ok", Modifier.weight(1f)) { close(chosen.toList()) }
        }
    }
}

// ------------------------------------------------------------------ import review (SPEC §14.19)

@Composable
fun ImportReviewScreen(header: String, files: List<Mp3>, close: (List<Mp3>?) -> Unit) {
    val unchecked = remember { mutableStateListOf<Int>() }
    Column(Modifier.fillMaxSize()) {
        Txt(header, 17.sp, maxLines = 3, modifier = Modifier.padding(6.dp))
        Sep()
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(files.indices.toList()) { i ->
                val m = files[i]
                SongRow(m, path = Fmt.fullPathShort(m), checked = i !in unchecked, onClick = { if (i in unchecked) unchecked.remove(i) else unchecked.add(i) })
                Sep()
            }
        }
        Row {
            Bttn("cancel", Modifier.weight(1f)) { close(null) }
            Bttn("do it!", Modifier.weight(1f)) { close(files.filterIndexed { i, _ -> i !in unchecked }) }
        }
    }
}
