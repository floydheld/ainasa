package com.ainasa.work

import com.ainasa.BuildConfig
import com.ainasa.playback.PlayerCore
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider

import com.ainasa.data.FileOps
import com.ainasa.data.TagIO
import com.ainasa.domain.Fmt
import com.ainasa.domain.InSync
import com.ainasa.domain.MixDef
import com.ainasa.domain.MixEngine
import com.ainasa.domain.Mp3
import com.ainasa.domain.Queries
import com.ainasa.domain.Selector
import com.ainasa.domain.Titles
import com.ainasa.ui.AlbumScreen
import com.ainasa.ui.BedtimeScreen
import com.ainasa.ui.BtManagerScreen
import com.ainasa.ui.Choice
import com.ainasa.ui.ChoiceResult
import com.ainasa.ui.ComparerScreen
import com.ainasa.ui.ConflictResolverScreen
import com.ainasa.ui.FolderManagerScreen
import com.ainasa.ui.GenreChooserScreen
import com.ainasa.ui.LogViewerScreen
import com.ainasa.ui.MixEditorScreen
import com.ainasa.ui.MixManagerScreen
import com.ainasa.ui.PickKind
import com.ainasa.ui.PickRequest
import com.ainasa.ui.PickResult
import com.ainasa.ui.PickerScreen
import com.ainasa.ui.PlayeventEditorScreen
import com.ainasa.ui.PreferencesScreen
import com.ainasa.ui.QueueScreen
import com.ainasa.ui.SleepStatsScreen
import com.ainasa.ui.StatsScreen
import com.ainasa.ui.TagEditorScreen
import com.ainasa.ui.VIEW_BY_GENRE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime

/**
 * The library workflows of SPEC §9 and the menus of §9.12, written once against the suspend
 * dialog primitives (enasa: App.*).
 */
class Flows(private val core: PlayerCore) {
    private val g get() = core.g
    private val ui get() = g.ui
    private val store get() = g.store
    private val lib get() = g.store.lib.value
    private val playa get() = core.playa

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    /** the bedtime screen; opening it forces state normal (SPEC §14.16) */
    fun openBedtime() {
        if (ui.isOpen("bedtime")) return
        core.bedtime.forceNormal()
        ui.open("bedtime") { close -> BedtimeScreen(close) }
    }

    fun noSong() = ui.launch { ui.message("error", "currently there is no mp3 playing or loaded!!!") }

    private fun s(n: Int) = if (n == 1) "song" else "songs"

    // ------------------------------------------------------------------ navigation

    fun openQueue() = ui.open("queue") { close -> QueueScreen(close) }

    fun openPicker(kind: PickKind) = ui.open("picker") { close ->
        PickerScreen(PickRequest(kind, forPlaylist = true, persist = true)) { close(it) }
    }

    suspend fun pick(req: PickRequest): PickResult? = ui.screen("picker") { close -> PickerScreen(req, close) }

    fun openMixEditor(mix: MixDef?) = ui.open("mixeditor") { close -> MixEditorScreen(mix, close) }

    fun openFolderManager() = ui.open("folders") { close -> FolderManagerScreen(close) }

    /** the album button (SPEC §14.21) */
    fun openAlbums() {
        if (lib.folders.isEmpty()) {
            ui.launch { ui.message("error", "set up a folder first") }; return
        }
        ui.open("albummix") { close -> AlbumScreen(close) }
    }

    fun menu() = ui.launch {
        val state = core.bedState.value.label
        val entries = listOf(
            Choice("preferences"), Choice("manage folders"), Choice("manage mixes"), Choice("manage bluetooth devices"),
            Choice("start/stop bedtime", suffix = { "(state: $state)" to emptyList() }),
            Choice("treat similar songs"), Choice("stats"), Choice("sleep statistics"), Choice("backup and restore"), Choice("show log"),
        )
        when (ui.choose("menu", null, entries)) {
            0 -> ui.open("preferences") { PreferencesScreen() }
            1 -> openFolderManager()
            2 -> ui.open("mixes") { close -> MixManagerScreen(close) }
            3 -> ui.open("bluetooth") { close -> BtManagerScreen(close) }
            4 -> bedtimeMenu()
            5 -> treatSimilar()
            6 -> ui.open("stats") { StatsScreen() }
            7 -> ui.open("sleepstats") { SleepStatsScreen() }
            8 -> backupMenu()
            9 -> ui.open("log") { LogViewerScreen() }
        }
    }

    /** SPEC §15.0 */
    private suspend fun backupMenu() {
        val b = core.backups
        val where = g.settings.backupFolder?.let { "backup folder:\n$it" } ?: "no backup folder selected"
        when (ui.choose("backup and restore", where, listOf(Choice("back up everything"), Choice("restore everything"), Choice("select backup folder")))) {
            0 -> b.backupAll()
            1 -> b.restoreAll()
            2 -> b.selectBackupFolderS()
        }
    }

    private suspend fun bedtimeMenu() {
        val b = core.bedtime
        if (b.state == com.ainasa.domain.BedState.NORMAL) {
            openBedtime(); return
        }
        val remain = ((b.lullabyEnd - System.currentTimeMillis()) / 60_000).toInt().coerceAtLeast(0)
        var msg = "${Fmt.hmm(remain)} to sleep"
        if (b.alarmAt > 0) {
            val t = java.time.Instant.ofEpochMilli(b.alarmAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
            msg += "\nalarm at %d:%02d".format(t.hour, t.minute)
        }
        if (ui.polar("abort bedtime?", msg)) b.toNormal("manual")
    }

    // ------------------------------------------------------------------ queueing (SPEC §9.11)

    /**
     * stats and play-event view (SPEC §14.14, §14.15): a song into the queue — its file in the
     * primary folder if it has one there, else its first file
     */
    fun queueSong(songId: Long, origin: String) = ui.launch {
        val files = store.lib.value.filesBySong[songId].orEmpty()
        val prim = g.primaryFolder
        val f = files.firstOrNull { prim != null && it.folder?.id == prim.id } ?: files.firstOrNull()
        if (f == null) {
            g.toast("no file of this song"); return@launch
        }
        mp3sForPlaylist(listOf(f), origin)
    }

    suspend fun mp3sForPlaylist(files: List<Mp3>, origin: String): Boolean {
        if (files.isEmpty()) {
            g.toast("no songs"); return false
        }
        val n = files.size
        val q = playa.queue.value
        if (q.left == 0) {
            playa.newPlaylist(files, origin)
            g.toast("new playlist with $n song(s) created")
            return true
        }
        val i = ui.choose(
            "where would you like these $n songs?", "you still have ${q.left} songs queued",
            listOf(Choice("new playlist"), Choice("insert after current"), Choice("append at the end")),
            if (n <= 30) files else emptyList(),
        ) ?: return false
        when (i) {
            0 -> {
                playa.newPlaylist(files, origin); g.toast("new playlist with $n song(s) created")
            }
            1 -> {
                playa.insertAfterCurrent(files, origin); g.toast("inserted $n song(s)")
            }
            2 -> {
                playa.append(files, origin); g.toast("appended $n song(s) to current playlist")
            }
        }
        return true
    }

    // ------------------------------------------------------------------ mixes

    fun pickAndPlayMix() = ui.launch {
        val mixes = io { store.mixes() }
        if (mixes.isEmpty()) {
            ui.message("no", "no mix found in storage"); return@launch
        }
        val i = ui.choose("pick a mix", null, mixes.map { Choice(it.name ?: "") }) ?: return@launch
        val mix = mixes[i]
        val pr = ui.progress("load mix", "mix: ${mix.name}")
        try {
            val files = withContext(Dispatchers.Default) { MixEngine().evaluate(lib, mix).files }
            pr.set(0, 0, "mix: ${mix.name}\nsongs: ${files.size}")
            playa.newPlaylist(files, "mix: ${mix.name}")
            g.toast("new playlist with ${files.size} song(s) created")
        } finally {
            pr.close()
        }
    }

    fun genreMix() = ui.launch {
        val prim = g.primaryFolder ?: run { ui.message("error", "set up a folder first"); return@launch }
        val r = pick(PickRequest(PickKind.GENRE, forPlaylist = false, persist = false, folders = listOf(prim.name))) ?: return@launch
        if (r.selectors.isEmpty()) return@launch
        val rankings = io { store.genreMixes() }
        val i = ui.choose("ranking", null, rankings.map { Choice(it.first) }) ?: return@launch
        val (name, sorting) = rankings[i]
        val label = "$name: " + r.selectors.joinToString(", ") { "[${it.genre}]" }
        val pr = ui.progress("load genre mix", "genre mix: ${r.selectors.joinToString(", ") { it.genre ?: "" }} : $name")
        try {
            val mix = MixDef(null).addSources(r.folders, r.selectors).copy(sorting = sorting)
            val files = withContext(Dispatchers.Default) { MixEngine().evaluate(lib, mix).files }
            pr.set(0, 0, "genre mix: ${r.selectors.joinToString(", ") { it.genre ?: "" }} : $name\nsongs: ${files.size}")
            playa.newPlaylist(files, label)
            g.toast("new playlist with ${files.size} song(s) created")
        } finally {
            pr.close()
        }
    }

    // ------------------------------------------------------------------ "this song" menus (SPEC §9.12)

    suspend fun thisSongMenu(files0: List<Mp3>) {
        val files = files0.ifEmpty { listOfNotNull(playa.currentFile) }
        if (files.isEmpty()) {
            ui.message("error", "currently there is no mp3 playing or loaded!!!"); return
        }
        val i = ui.choose(if (files.size == 1) "this song" else "these songs", null, listOf(Choice("find"), Choice("edit"), Choice("share")), files) ?: return
        when (i) {
            0 -> find(files)
            1 -> edit(files)
            2 -> share(files)
        }
    }

    fun findMenu(files: List<Mp3>) = ui.launch { find(files) }
    fun editMenu(files: List<Mp3>) = ui.launch { edit(files) }
    fun shareMenu(files: List<Mp3>) = ui.launch { share(files) }

    private suspend fun find(files: List<Mp3>) {
        if (files.isEmpty()) return
        if (files.size > 1) {
            ui.message("find", "only available for one song"); return
        }
        val m = files[0]
        when (ui.choose("find", null, listOf(Choice("show related songs"), Choice("search youtube"), Choice("search web")), files)) {
            0 -> relatedSongs(m)
            1 -> startActivity(Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", m.artist + " " + m.titleUni))
            2 -> startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", m.artist + " " + m.titleUni))
        }
    }

    private suspend fun edit(files: List<Mp3>) {
        if (files.isEmpty()) return
        val one = files.size == 1
        val c = mutableListOf(Choice(if (one) "edit tag" else "edit tags"))
        val canMove = lib.folders.size > 1
        if (canMove) c.add(Choice("edit and move"))
        c.add(Choice(if (one) "delete audio file" else "delete audio files"))
        val i = ui.choose("edit", null, c, files) ?: return
        when (c[i].text) {
            "edit tag", "edit tags" -> editTagsS(files)
            "edit and move" -> editAndMoveS(files)
            else -> deleteS(files)
        }
    }

    private suspend fun share(files: List<Mp3>) {
        if (files.isEmpty()) return
        val hasAlbum = files.any { it.album.isNotEmpty() }
        val c = mutableListOf(Choice("add song to a mix"), Choice("share enasa-link to artist"))
        if (hasAlbum) c.add(Choice("share enasa-link to album"))
        c.add(Choice("share enasa-link to song"))
        c.add(Choice("share file"))
        val i = ui.choose("share", null, c, files) ?: return
        when (c[i].text) {
            "add song to a mix" -> addToMix(files)
            "share enasa-link to artist" -> shareLinks(files.map { Selector.artist(it.artist) })
            "share enasa-link to album" -> shareLinks(files.filter { it.album.isNotEmpty() }.map {
                Selector.album(if (Queries.isAlbumCompilation(lib, it.album)) "" else it.artist, it.album)
            })
            "share enasa-link to song" -> shareLinks(files.map { Selector(artist = it.artist, titleUni = it.titleUni) })
            "share file" -> shareFiles(files)
        }
    }

    private suspend fun addToMix(files: List<Mp3>) {
        val mixes = io { store.mixes() }
        if (mixes.isEmpty()) {
            ui.message("no", "no mix found in storage"); return
        }
        val i = ui.choose("pick a mix to add it to", null, mixes.map { Choice(it.name ?: "") }) ?: return
        val mix = mixes[i].addSources(lib.folders.map { it.name }, files.map { Selector.title(it) })
        store.saveMix(mix)
        g.toast("mix ${mix.name} saved")
    }

    private fun startActivity(i: Intent) {
        try {
            g.ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            if (i.`package` != null) startActivity(Intent(i).setPackage(null)) else g.log.warning("no app for that: ${e.message}")
        }
    }

    private fun shareLinks(sel: List<Selector>) {
        val text = sel.distinctBy { it.toLink().lowercase() }.joinToString("\n") { it.toLink() }
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "enasa").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(i, "share song(s) with a friend"))
    }

    fun uriFor(m: Mp3): Uri = FileProvider.getUriForFile(g.ctx, BuildConfig.APPLICATION_ID + ".files", File(m.fullPath))

    private fun shareFiles(files: List<Mp3>) {
        val i = if (files.size == 1) Intent(Intent.ACTION_SEND).setType(TagIO.mimeType(files[0].filename)).putExtra(Intent.EXTRA_STREAM, uriFor(files[0]))
        else Intent(Intent.ACTION_SEND_MULTIPLE).setType("audio/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { uriFor(it) }))
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "share song with a friend").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    // ------------------------------------------------------------------ related songs (SPEC §9.10)

    suspend fun relatedSongs(m: Mp3) {
        val all = lib.folders.map { it.name }
        val compilation = m.album.isNotEmpty() && Queries.isAlbumCompilation(lib, m.album)
        fun count(sel: Selector): suspend () -> Pair<String, List<Int>> = {
            val (n, c) = Queries.countWithColors(lib, all, sel); "($n)" to c
        }
        fun countSearch(t: String): suspend () -> Pair<String, List<Int>> = {
            val (n, c) = Queries.countSearch(lib, all, t); "($n)" to c
        }
        val c = ArrayList<Pair<Choice, suspend () -> Unit>>()
        val artistSel = Selector.artist(m.artist)
        c.add(Choice(m.artist, suffix = count(artistSel)) to {
            val v = if (Queries.hasAlbums(lib, m.artist)) "songs (by artist, album)" else "songs (by artist)"
            openRelated(PickRequest(PickKind.TITLE, true, false, drill = PickKind.TITLE to artistSel, drillView = v))
        })
        if (m.album.isNotEmpty()) {
            val sel = Selector.album(if (compilation) "" else m.artist, m.album)
            c.add(Choice(if (compilation) m.album else "${m.artist} - ${m.album}", suffix = count(sel)) to {
                openRelated(PickRequest(PickKind.TITLE, true, false, drill = PickKind.TITLE to sel, drillView = if (compilation) "songs (by album)" else "songs (by artist, album)"))
            })
        }
        val songSel = Selector(artist = m.artist, titleUni = m.titleUni)
        c.add(Choice("${m.artist} - ${m.titleUni}", suffix = count(songSel)) to {
            compare(Queries.filesOfSong(lib, m.artist, m.titleUni))
        })
        c.add(Choice("search for ${m.artist}", suffix = countSearch(m.artist)) to {
            openRelated(PickRequest(PickKind.TITLE, true, false, search = m.artist))
        })
        c.add(Choice("search for ${m.titleUni}", suffix = countSearch(m.titleUni)) to {
            openRelated(PickRequest(PickKind.TITLE, true, false, search = m.titleUni))
        })
        val i = ui.choose("show related songs", null, c.map { it.first }, listOf(m)) ?: return
        c[i].second()
    }

    private fun openRelated(req: PickRequest) = ui.open("picker") { close -> PickerScreen(req) { close(it) } }

    /** links (SPEC §13.6) */
    fun openLink(sel: Selector) {
        val view = when (sel.kind) {
            Selector.Kind.ARTIST -> if (Queries.hasAlbums(lib, sel.artist!!)) "songs (by artist, album)" else "songs (by artist)"
            Selector.Kind.ALBUM -> if (sel.artist!!.isEmpty()) "songs (by album)" else "songs (by artist, album)"
            Selector.Kind.GENRE -> VIEW_BY_GENRE
            else -> "songs (by artist, album)"
        }
        openRelated(PickRequest(PickKind.TITLE, true, false, drill = PickKind.TITLE to sel, drillView = view))
    }

    // ------------------------------------------------------------------ in sync (SPEC §9.6)

    private fun readTag(m: Mp3): Mp3? = try {
        TagIO.readInto(m)
    } catch (_: Exception) {
        null
    }

    /** returns the files as they are now (tag = database), or null if the edit must be abandoned */
    suspend fun ensureInSync(files: List<Mp3>): List<Mp3>? {
        val pr = if (files.size > 1) ui.progress("checking integrity...") else null
        try {
            val out = ArrayList<Mp3>()
            for ((i, ref) in files.withIndex()) {
                pr?.set(i, files.size, null, ref)
                val db = lib.byId[ref.id]
                if (db == null) {
                    ui.message("error", "not in lib:\n${Fmt.fullPathShort(ref)}"); return null
                }
                val tag = io { readTag(db) }
                if (tag == null) {
                    ui.message("error", "can't read tag:\n${Fmt.fullPathShort(ref)}"); return null
                }
                val r = when {
                    InSync.inSync(ref, tag) && InSync.inSync(ref, db) -> db
                    InSync.inSync(tag, db) -> {
                        g.log.info("stale data of ${Fmt.fullPathShort(ref)}, using the database"); db
                    }
                    InSync.inSync(ref, db) || InSync.inSync(ref, tag) -> resolve(db, tag, "lib", "tag") ?: return null
                    else -> {
                        g.log.warning("${Fmt.fullPathShort(ref)}: memory, tag and database all differ"); return null
                    }
                }
                out.add(r)
            }
            return out
        } finally {
            pr?.close()
        }
    }

    /** conflict resolver + sync (SPEC §14.11); null = unresolved */
    suspend fun resolve(a: Mp3, b: Mp3, nameA: String, nameB: String): Mp3? {
        while (true) {
            val chosen: Mp3 = ui.screen("conflict") { close -> ConflictResolverScreen(a, b, nameA, nameB, close) } ?: return null
            val r = sync(chosen.copy(id = a.id, folder = a.folder, filename = a.filename, duration = a.duration))
            if (r != null) return r
            if (!ui.polar("note", "because of the error the mp3 below is left unchanged. retry?", songs = listOf(a))) return null
        }
    }

    // ------------------------------------------------------------------ applying an edit (SPEC §9.5)

    private fun exactlyEqual(a: Mp3, b: Mp3) = a.artist == b.artist && a.titleUni == b.titleUni && a.titleFix == b.titleFix &&
        a.album == b.album && a.track == b.track && a.year == b.year && a.genres == b.genres

    /** writes tag and database; returns the file as it is now, or null after a reported failure */
    suspend fun sync(m: Mp3): Mp3? {
        val db = lib.byId[m.id]
        if (db == null) {
            ui.message("error", "not in lib:\n${Fmt.fullPathShort(m)}"); return null
        }
        val songChanged = db.artist != m.artist || db.titleUni != m.titleUni
        val others = if (songChanged) lib.files.filter { it.songId == db.songId && it.id != m.id } else emptyList()
        val paths = listOf(m.fullPath) + others.map { it.fullPath }
        playa.beginBlock(paths)
        val pr = ui.progress("applying", Fmt.artistTitle(m))
        try {
            val tag = io { readTag(db) }
            if (tag == null) {
                ui.message("error", "can't read tag:\n${Fmt.fullPathShort(m)}"); return null
            }
            if (exactlyEqual(m, tag) && exactlyEqual(m, db)) return db
            val changedOthers = others.map { it.copy(artist = m.artist, titleUni = m.titleUni) }
            val l = lib
            val dups = (listOf(m) + changedOthers).mapNotNull { x ->
                l.files.firstOrNull { it.id != x.id && it.id !in others.map { o -> o.id } && it.id != m.id && InSync.sameIdentity(it, x) }
            }
            if (dups.isNotEmpty()) {
                ui.message("duplicate", "the changes aren't possible because the following songs would be duplicates:", dups)
                return null
            }
            if (songChanged) {
                val target = l.files.filter { it.songId != db.songId && it.artist.equals(m.artist, true) && it.titleUni.equals(m.titleUni, true) }
                val targetSong = l.songs.values.firstOrNull { it.id != db.songId && it.artist.equals(m.artist, true) && it.titleUni.equals(m.titleUni, true) }
                if (targetSong != null && !ui.polar("merging song", "mp3(s) found with same song, they will share the merged statistics, ok?", songs = target)) return null
            }
            val err = io { try { TagIO.write(m); null } catch (e: Exception) { e.message } }
            if (err != null) {
                g.log.warning("writing tag ${Fmt.fullPathShort(m)} failed\n$err")
                ui.message("error writing tag", "writing tag ${Fmt.fullPathShort(m)} failed\n$err")
                return null
            }
            for ((i, o) in changedOthers.withIndex()) {
                while (true) {
                    val e = io { try { TagIO.write(o); null } catch (ex: Exception) { ex.message } }
                    if (e == null) break
                    val c = ui.choose(
                        "error writing tag",
                        "this file's (${i + 1}/${changedOthers.size} of the affected) tag could not be written. the database must still be updated and this song will have wrong tag data",
                        listOf(Choice("retry"), Choice("continue")), listOf(o),
                    )
                    if (c != 0) break
                }
            }
            store.updateFiles(listOf(m) + changedOthers)
            g.log.info("applied: ${Fmt.fullPathShort(m)}")
            return lib.byId[m.id]
        } finally {
            pr.close()
            playa.endBlock()
        }
    }

    // ------------------------------------------------------------------ edit genre / tags / move / delete (SPEC §9.7)

    suspend fun chooseGenres(files: List<Mp3>): List<String>? = ui.screen("genres") { close -> GenreChooserScreen(files, close) }

    /** the genre chooser without files, starting from [chosen] (the album screen's genre filter, SPEC §14.21) */
    suspend fun chooseGenreFilter(chosen: List<String>): List<String>? = ui.screen("genres") { close -> GenreChooserScreen(emptyList(), close, chosen) }

    fun editGenre(files: List<Mp3>) = ui.launch {
        val f = ensureInSync(files) ?: return@launch
        val g = chooseGenres(f) ?: return@launch
        for (m in f) {
            if (InSync.sameGenres(m.genres, g) && m.genres == g) continue
            if (sync(m.copy(genres = g)) == null &&
                !ui.polar("note", "because of the error the title below is left unchanged. continue?", songs = listOf(m))
            ) return@launch
        }
    }

    fun editTags(files: List<Mp3>) = ui.launch { editTagsS(files) }

    suspend fun editTagsS(files: List<Mp3>): List<Mp3>? {
        val f = ensureInSync(files) ?: return null
        val edited: List<Mp3> = ui.screen("tageditor") { close -> TagEditorScreen(f, close) } ?: return null
        val out = ArrayList<Mp3>()
        for (m in edited) {
            val r = sync(m)
            if (r == null) {
                if (!ui.polar("note", "because of the error the title below is left unchanged. continue?", songs = listOf(m))) break
                lib.byId[m.id]?.let { out.add(it) }
            } else out.add(r)
        }
        return out
    }

    fun editAndMove(files: List<Mp3>) = ui.launch { editAndMoveS(files) }

    suspend fun editAndMoveS(files: List<Mp3>) {
        val f = ensureInSync(files) ?: return
        val g = chooseGenres(f) ?: return
        val folders0 = f.mapNotNull { it.folder?.id }.distinct()
        val targets = lib.folders.filter { !(folders0.size == 1 && folders0[0] == it.id) }
        val preview = f.map { it.copy(genres = g) }
        val i = ui.choose("move to folder", null, targets.map { Choice(it.name, listOf(it.color)) }, preview) ?: return
        val target = targets[i]
        for (m in f) {
            playa.beginBlock(listOf(m.fullPath))
            try {
                var cur: Mp3 = m
                if (!(InSync.sameGenres(m.genres, g) && m.genres == g)) cur = sync(m.copy(genres = g)) ?: continue
                if (cur.folder?.id != target.id) move(cur, target)
            } finally {
                playa.endBlock()
            }
        }
    }

    /** SPEC §9.7 move; returns false if skipped */
    suspend fun move(m: Mp3, target: com.ainasa.domain.Folder): Boolean {
        var name = m.filename
        while (File(target.path + name).exists()) {
            val next = FileOps.plusName(name)
            val c = ui.choose("move", "file '${target.path + name}' already exists, trying '${target.path + next}'", listOf(Choice("ok"), Choice("skip")))
            if (c != 0) return false
            name = next
        }
        playa.beginBlock(listOf(m.fullPath))
        try {
            while (true) {
                val err = io {
                    try {
                        FileOps.move(File(m.fullPath), File(target.path + name)); null
                    } catch (e: Exception) {
                        e.message ?: e.javaClass.simpleName
                    }
                }
                if (err == null) break
                val c = ui.choose("error moving", "${Fmt.fullPathShort(m)}\n$err", listOf(Choice("retry"), Choice("skip")))
                if (c != 0) return false
            }
            store.moveFile(m.id, target, name)
            g.log.info("moved ${Fmt.fullPathShort(m)} to ${target.name}:/$name")
            return true
        } finally {
            playa.endBlock()
        }
    }

    fun delete(files: List<Mp3>) = ui.launch { deleteS(files) }

    /** returns true if deleted */
    suspend fun deleteS(files: List<Mp3>): Boolean {
        if (files.isEmpty()) return false
        val ok = ui.polar(
            "really?", if (files.size == 1) "this file will be deleted. permanently." else "these files will be deleted. permanently.",
            "do it", "no!!", files,
        )
        if (!ok) return false
        playa.beginBlock(files.map { it.fullPath })
        try {
            for (m in files) {
                val f = File(m.fullPath)
                if (!f.exists()) ui.message("error", "the file doesn't exist:\n${m.fullPath}")
                else if (!io { f.delete() }) {
                    ui.message("error", "could not delete:\n${m.fullPath}"); continue
                }
                g.log.info("deleted ${Fmt.fullPathShort(m)}")
            }
            store.deleteFiles(files.map { it.id })
            return true
        } finally {
            playa.endBlock(fromTrackStart = true)
        }
    }

    fun editPlayevents(m: Mp3) = ui.open("playevents") { close -> PlayeventEditorScreen(m, close) }

    // ------------------------------------------------------------------ duplicates (SPEC §9.9)

    suspend fun compare(files: List<Mp3>): Boolean {
        if (files.size < 2) {
            ui.message("compare", "only one file of this song")
            return true
        }
        val f = ensureInSync(files) ?: return true
        return ui.screen<Boolean>("comparer") { close -> ComparerScreen(f, close) } ?: false
    }

    private fun treatSimilar() = ui.launch {
        val pr = ui.progress("loading")
        val groups = withContext(Dispatchers.Default) { Queries.songsWithMultipleFiles(lib) }
        pr.close()
        playa.beginBlock(null)
        try {
            for (g0 in groups) {
                val l = lib
                val g = g0.mapNotNull { l.byId[it.id] }
                if (g.size < 2) continue
                if (g.all { it.id in l.approvedDuplicates }) continue
                if (!compare(g)) break
            }
        } finally {
            playa.endBlock()
        }
    }

    /** "keep this and delete other" (SPEC §14.12 point 7) */
    suspend fun keepAndDeleteOther(keep: Mp3, other: Mp3): Boolean {
        if (!deleteS(listOf(other))) return false
        val sameFolder = keep.folder?.id == other.folder?.id
        val nameK = if (sameFolder) "0" else "from ${keep.folder?.name}"
        val nameO = if (sameFolder) "1" else "from ${other.folder?.name}"
        var k = lib.byId[keep.id] ?: return true
        if (!InSync.inSync(k, other)) {
            val values = other.copy(id = k.id, folder = k.folder, filename = k.filename, duration = k.duration, songId = k.songId)
            k = resolve(k, values, nameK, nameO) ?: k
        }
        val prim = g.primaryFolder
        if (prim != null && k.folder?.id != prim.id) move(k, prim)
        return true
    }

    // ------------------------------------------------------------------ scanning (SPEC §9.3)

    fun scan(folders: List<com.ainasa.domain.Folder>, full: Boolean) = ui.launch { scanS(folders, full) }

    private suspend fun scanS(folders: List<com.ainasa.domain.Folder>, full: Boolean) {
        if (!g.hasFileAccess()) {
            ui.message("error", "grant file access first"); return
        }
        val title = if (full) "sync folder" else "find new files"
        val access = ArrayList<String>()
        val dead = ArrayList<Mp3>()
        val fresh = ArrayList<Mp3>()
        val outOfSync = ArrayList<Pair<Mp3, Mp3>>()
        playa.beginBlock(null)
        try {
            val pr = ui.progress(title, "", cancellable = true)
            try {
                for (folder in folders) {
                    pr.set(0, 0, "looking for songs in database (${folder.name})")
                    val dbFiles = lib.files.filter { it.folder?.id == folder.id }
                    pr.set(0, 0, "looking for songs on storage (${folder.name})")
                    val names = io { FileOps.listAudio(File(folder.path)) { pr.cancelled } }
                    pr.check()
                    // file names are compared case-insensitively; a name whose case differs is corrected in the database
                    val diskNames = names.associateBy { it.lowercase() }
                    pr.set(0, 0, "checking for dead entries in database")
                    val byName = HashMap<String, Mp3>()
                    for (m0 in dbFiles) {
                        val disk = diskNames[m0.filename.lowercase()]
                        if (disk == null) {
                            dead.add(m0); continue
                        }
                        var m = m0
                        if (disk != m0.filename) {
                            store.moveFile(m0.id, folder, disk)
                            g.log.info("file name case corrected: ${Fmt.fullPathShort(m0)} -> $disk")
                            m = m0.copy(filename = disk)
                        }
                        byName[disk.lowercase()] = m
                    }
                    if (full) {
                        val list = byName.values.toList()
                        for ((i, m) in list.withIndex()) {
                            pr.check()
                            pr.set(i, list.size, "reading tags and checking with database", m)
                            val t = io { readTag(m) }
                            if (t == null) access.add(m.fullPath) else if (!InSync.inSync(m, t)) outOfSync.add(m to t)
                        }
                    }
                    val newNames = names.filter { it.lowercase() !in byName }
                    for ((i, n) in newNames.withIndex()) {
                        pr.check()
                        pr.set(i, newNames.size, "reading tags of newly found files\n$n")
                        val m = io {
                            try {
                                val f = TagIO.read(File(folder.path + n))
                                val (u, x) = Titles.split(f.title)
                                Mp3(
                                    artist = f.artist.trim(), titleUni = u, titleFix = x, album = f.album.trim(), track = f.track, year = f.year,
                                    genres = f.genres, duration = f.duration, folder = folder, filename = n,
                                )
                            } catch (_: Exception) {
                                null
                            }
                        }
                        if (m == null) access.add(folder.path + n) else fresh.add(withSongStats(m))
                    }
                }
            } finally {
                pr.close()
            }
            g.log.info("$title: ${access.size} access errors: ${access.joinToString("; ")}")
            g.log.info("$title: ${dead.size} dead entries: ${dead.joinToString("; ") { Fmt.fullPathShort(it) }}")
            g.log.info("$title: ${fresh.size} new: ${fresh.joinToString("; ") { Fmt.fullPathShort(it) }}")
            g.log.info("$title: ${outOfSync.size} out of sync: ${outOfSync.joinToString("; ") { Fmt.fullPathShort(it.first) }}")
            val msg = "${access.size} accesss errors\n${dead.size} dead database entries\n${fresh.size} new songs found\n${outOfSync.size} songs out of sync\n\n"
            if (dead.isEmpty() && fresh.isEmpty() && outOfSync.isEmpty()) {
                ui.message("result", msg + "nothing to do")
                if (access.isNotEmpty()) ui.message("access errors", access.joinToString("\n") + "\n\nnot doing anything about it...")
                return
            }
            if (!ui.polar("result", msg + "treating them now.. continue?")) return
            if (access.isNotEmpty()) ui.message("access errors", access.joinToString("\n") + "\n\nnot doing anything about it...")
            if (dead.isNotEmpty()) {
                val more = if (dead.size > 30) "\n(only showing 30)" else ""
                if (ui.polar("these songs..", "are about to be removed from database because ${dead.size} file(s) don't exist$more\nok?", "do it", "no!", dead.take(30))) {
                    store.deleteFiles(dead.map { it.id })
                }
            }
            if (fresh.isNotEmpty()) {
                val chosen: List<Mp3>? = ui.screen("import") { close ->
                    com.ainasa.ui.ImportReviewScreen("these songs..\nare about to be added to the database (${fresh.size})", fresh, close)
                }
                if (chosen != null) {
                    val pr2 = ui.progress("adding", "", cancellable = true)
                    try {
                        for ((i, m) in chosen.withIndex()) {
                            if (pr2.cancelled) break
                            pr2.set(i, chosen.size, null, m)
                            insertCheck(m)
                        }
                    } finally {
                        pr2.close()
                    }
                }
            }
            for ((m, t) in outOfSync) {
                val cur = lib.byId[m.id] ?: continue
                if (resolve(cur, t.copy(id = cur.id, songId = cur.songId), "lib", "tag") == null && !ui.polar("sync", "continue?")) break
            }
            core.hints.say("finished")
        } finally {
            playa.endBlock()
        }
    }

    /** SPEC §9.4; returns true if inserted */
    suspend fun insertCheck(m0: Mp3): Boolean {
        var m = m0
        var changed = false
        val path = m.fullPath
        val folder = m.folder ?: return false
        while (true) {
            val l = lib
            val rows = listOf(m)
            if (Queries.fileByPath(l, folder, m.filename) != null) {
                ui.message("error", "the song is already in the database:\n$path"); return false
            }
            if (m.artist.contains(';')) {
                m = m.copy(artist = ui.textInput("semicolon", "please remove all semicolons (;) in artist", m.artist, rows) ?: return false); changed = true; continue
            }
            if (m.titleUni.contains(';')) {
                m = m.withTitle(ui.textInput("semicolon", "please remove all semicolons (;) in titleUni", m.title, rows) ?: return false); changed = true; continue
            }
            if (m.artist.isBlank()) {
                m = m.copy(artist = ui.textInput("artist", "please enter the artist for this song", "", rows)?.trim() ?: return false); changed = true; continue
            }
            if (m.titleUni.isBlank()) {
                m = m.withTitle(ui.textInput("title", "please enter the title for this song", "", rows) ?: return false); changed = true; continue
            }
            val maxYear = java.time.Year.now().value + 1
            if (m.year != 0 && m.year !in 1000..maxYear) {
                val t = ui.textInput("year", "please enter the year for this song", m.year.toString(), rows) ?: return false
                m = m.copy(year = t.toIntOrNull() ?: 0); changed = true; continue
            }
            val existing = Queries.fileByIdentity(l, m.artist, m.album, m.titleUni, m.titleFix)
            if (existing != null) {
                val c = ui.choose(
                    "duplicate",
                    "the first song below is already in the database.\nin order to add the second song below you have to change one of the following:",
                    listOf(Choice("artist"), Choice("album"), Choice("title"), Choice("skip"), Choice("add (duplicate)")),
                    listOf(existing, m),
                ) ?: return false
                when (c) {
                    0 -> m = m.copy(artist = ui.textInput("artist", "artist", m.artist, rows) ?: continue)
                    1 -> m = m.copy(album = ui.textInput("album", "album", m.album, rows) ?: continue)
                    2 -> m = m.withTitle(ui.textInput("title", "title", m.title, rows) ?: continue)
                    3 -> return false
                    4 -> if (m.titleFix.isNotEmpty()) {
                        ui.message("sorry", "can't add (duplicate) because there is ${m.titleFix}"); continue
                    } else m = m.copy(titleFix = "(duplicate)")
                }
                changed = true
                continue
            }
            // spelling (SPEC §9.4 point 7): texts are case-insensitive, so a different case is the same artist,
            // song or album; the database keeps its spelling, the tag is left as it is (no question, no rewrite)
            Queries.artistSpelling(l, m.artist)?.let { m = m.copy(artist = it) }
            Queries.titleUniSpelling(l, m.artist, m.titleUni)?.let { m = m.copy(titleUni = it) }
            if (m.album.isNotEmpty()) (Queries.albumSpelling(l, m.artist, m.album) ?: Queries.albumSpelling(l, m.album))?.let { m = m.copy(album = it) }
            // album-year consistency (SPEC §9.4 point 8)
            if (m.album.isNotEmpty()) {
                val albumFiles = l.files.filter { it.artist.equals(m.artist, true) && it.album.equals(m.album, true) }
                val years = (albumFiles.map { it.year } + m.year).distinct().sorted()
                if (albumFiles.isNotEmpty() && years.size > 1) {
                    core.hints.errorBeep()
                    val c = ui.choose("${m.artist} - ${m.album}\nWhat is the year for this album?", null, years.map { Choice(it.toString()) } + Choice("ignore"), albumFiles + m)
                    if (c != null && c < years.size) {
                        val y = years[c]
                        for (f in albumFiles) if (f.year != y) sync(f.copy(year = y))
                        if (m.year != y) {
                            m = m.copy(year = y); changed = true
                        }
                    }
                }
            }
            break
        }
        if (changed) {
            val mm = m
            val err = io { try { TagIO.write(mm); null } catch (e: Exception) { e.message } }
            if (err != null) {
                ui.message("error writing tag", "writing tag ${Fmt.fullPathShort(m)} failed\n$err"); return false
            }
        }
        return try {
            store.insertFile(m)
            g.log.info("added ${Fmt.fullPathShort(m)}")
            true
        } catch (e: Exception) {
            ui.message("error", "${Fmt.fullPathShort(m)}\n${e.message}"); false
        }
    }

    // ------------------------------------------------------------------ restructure (SPEC §9.8)

    fun restructure(folder: com.ainasa.domain.Folder) = ui.launch {
        val files = lib.files.filter { it.folder?.id == folder.id }
        if (!ui.polar("Do you really..", "..want to restructure all (previously read in) songs? (${files.size})\n${folder.path}")) return@launch
        var processed = 0
        var failed = 0
        var moved = 0
        playa.beginBlock(null)
        val pr = ui.progress("restructure files", "", cancellable = true)
        try {
            val all = lib.files
            val aa = all.groupingBy { it.artist.lowercase() + "\u0000" + it.album.lowercase() }.eachCount()
            val ar = all.groupingBy { it.artist.lowercase() }.eachCount()
            val al = all.groupingBy { it.album.lowercase() }.eachCount()
            for ((i, m0) in files.withIndex()) {
                if (pr.cancelled) break
                pr.set(i, files.size, null, m0)
                processed++
                val m = io { readTag(m0) } ?: m0
                val target = com.ainasa.domain.Restructure.target(
                    m, com.ainasa.domain.Restructure.extension(m0.filename),
                    aa[m.artist.lowercase() + "\u0000" + m.album.lowercase()] ?: 0, ar[m.artist.lowercase()] ?: 0, al[m.album.lowercase()] ?: 0,
                )
                if (target == m0.filename) continue
                val dest = File(folder.path + target)
                if (dest.exists() && !dest.path.equals(m0.fullPath, true)) {
                    failed++
                    ui.message("Error moving", "The destination file already exists:\n${dest.path}")
                    if (ui.choose("Now?", null, listOf(Choice("continue"), Choice("abort"))) != 0) break
                    continue
                }
                val err = io { try { FileOps.rename(File(m0.fullPath), dest); null } catch (e: Exception) { e.message } }
                if (err != null) {
                    failed++
                    ui.message("Error moving", "${m0.fullPath}\n$err")
                    if (ui.choose("Now?", null, listOf(Choice("continue"), Choice("abort"))) != 0) break
                    continue
                }
                store.moveFile(m0.id, folder, target)
                moved++
            }
        } finally {
            pr.close()
            playa.endBlock()
        }
        var msg = "$processed file(s) processed"
        if (failed > 0) msg += "\n$failed file(s) could not be moved"
        msg += "\n$moved file(s) moved"
        g.log.info("restructure ${folder.name}: " + msg.replace('\n', ','))
        core.hints.say("finished")
        ui.message("Result", msg)
        if (ui.polar("Clean up..", ".. all the empty directories?\n${folder.path}")) {
            val n = io { FileOps.deleteEmptyDirs(File(folder.path)) }
            g.toast("$n empty directories removed")
        }
    }

    // ------------------------------------------------------------------ intents (SPEC §13.6)

    fun handleIntent(i: Intent) {
        when (i.action) {
            Intent.ACTION_VIEW -> {
                val data = i.data ?: return
                if (data.scheme == "http" || data.scheme == "https") {
                    val sel = Selector.fromLink(data.toString()) ?: return
                    ui.launch {
                        core.ready.first { it }
                        openLink(sel)
                    }
                } else receiveAudio(listOf(data))
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val u = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
                receiveAudio(listOf(u))
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val l = i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: return
                receiveAudio(l)
            }
        }
    }

    private fun pathOf(u: Uri): String? {
        if (u.scheme == "file") return u.path
        return try {
            g.ctx.contentResolver.query(u, arrayOf("_data"), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }

    private fun receiveAudio(uris: List<Uri>) = ui.launch {
        core.ready.first { it }
        val queue = ArrayList<Mp3>()
        for (u in uris) {
            val path = pathOf(u)?.takeIf { File(it).exists() }
            val folder = path?.let { p -> lib.folders.firstOrNull { p.startsWith(it.path, true) } }
            if (path != null && folder != null) {
                val rel = path.substring(folder.path.length)
                val known = Queries.fileByPath(lib, folder, rel)
                if (known != null) {
                    queue.add(known); continue
                }
                val m = io { readNew(File(path), folder, rel) } ?: continue
                if (insertCheck(m)) Queries.fileByPath(lib, folder, rel)?.let { queue.add(it) }
                continue
            }
            if (lib.folders.isEmpty()) {
                ui.message("error", "set up a folder first"); return@launch
            }
            val default = lib.folders.indexOfFirst { it.name.equals("inbox", true) }
            val order = if (default > 0) listOf(lib.folders[default]) + lib.folders.filterIndexed { i, _ -> i != default } else lib.folders
            val c = ui.choose("copy to which folder?", null, order.map { Choice(it.name, listOf(it.color)) }) ?: continue
            val target = order[c]
            val name = displayName(u) ?: path?.let { File(it).name } ?: continue
            var rel = name
            while (File(target.path + rel).exists()) rel = FileOps.plusName(rel)
            val ok = io {
                try {
                    g.ctx.contentResolver.openInputStream(u)?.use { inp -> File(target.path + rel).outputStream().use { inp.copyTo(it) } } != null
                } catch (e: Exception) {
                    g.log.warning("copying $name failed: ${e.message}"); false
                }
            }
            if (!ok) continue
            val m = io { readNew(File(target.path + rel), target, rel) } ?: continue
            if (insertCheck(m)) Queries.fileByPath(lib, target, rel)?.let { queue.add(it) }
        }
        if (queue.isNotEmpty()) mp3sForPlaylist(queue, "picked by Title")
    }

    private fun displayName(u: Uri): String? = try {
        g.ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (_: Exception) {
        u.lastPathSegment
    }

    /**
     * a file that is not in the database yet may belong to a song that is (statistics outlive
     * files, SPEC §3.3): show that song's play info instead of "never played"
     */
    private fun withSongStats(m: Mp3): Mp3 {
        val id = store.songIdOf(m.songKey()) ?: return m
        return m.copy(playInfo = store.playInfoOf(id))
    }

    private fun readNew(f: File, folder: com.ainasa.domain.Folder, rel: String): Mp3? = try {
        val t = TagIO.read(f)
        val (u, x) = Titles.split(t.title)
        withSongStats(Mp3(artist = t.artist.trim(), titleUni = u, titleFix = x, album = t.album.trim(), track = t.track, year = t.year, genres = t.genres, duration = t.duration, folder = folder, filename = rel))
    } catch (e: Exception) {
        g.log.warning("can't read tag of ${f.path}: ${e.message}"); null
    }

    // ------------------------------------------------------------------ automatag (SPEC §14.10)

    private val AUTOMATAG = "com.fillobotto.mp3tagger"

    fun automatagInstalled() = try {
        g.ctx.packageManager.getPackageInfo(AUTOMATAG, 0); true
    } catch (_: Exception) {
        false
    }

    /** hands the files to AutomaTag; returns when ainasa is in the foreground again */
    suspend fun automatag(files: List<Mp3>) {
        val uris = ArrayList(files.map { uriFor(it) })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.setType("audio/*").setPackage(AUTOMATAG).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        for (u in uris) g.ctx.grantUriPermission(AUTOMATAG, u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        playa.beginBlock(files.map { it.fullPath })
        try {
            startActivity(i)
            kotlinx.coroutines.delay(1500)
            while (!ui.foreground) kotlinx.coroutines.delay(500)
        } finally {
            playa.endBlock()
        }
    }


}
