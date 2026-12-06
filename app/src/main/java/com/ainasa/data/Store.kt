package com.ainasa.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.ainasa.domain.BtDevice
import com.ainasa.domain.Esteem
import com.ainasa.domain.Folder
import com.ainasa.domain.Fmt
import com.ainasa.domain.Lib
import com.ainasa.domain.MixDef
import com.ainasa.domain.Mp3
import com.ainasa.domain.PlayInfo
import com.ainasa.domain.Playevent
import com.ainasa.domain.SleepStats
import com.ainasa.domain.SongKey
import com.ainasa.domain.SongKeyRow
import com.ainasa.domain.Sorting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The one writer of the database (SPEC §2.3). Keeps the whole library in memory as [lib];
 * every write runs in a transaction and then refreshes the snapshot.
 */
class Store(private var dbProvider: () -> AinasaDb, private val limit: () -> Int) {
    private val mutex = Mutex()
    private var dbInstance: AinasaDb? = null
    val db: AinasaDb get() = dbInstance ?: dbProvider().also { dbInstance = it }
    private val sql get() = db.sql

    private val _lib = MutableStateFlow(Lib.EMPTY)
    val lib: StateFlow<Lib> = _lib
    private var version = 0L

    /** play info per song id (all songs, also those without files) */
    private val playInfos = HashMap<Long, PlayInfo>()

    // ------------------------------------------------------------------ helpers

    private inline fun <T> Cursor.rows(f: (Cursor) -> T): List<T> = use { c ->
        val out = ArrayList<T>(c.count)
        while (c.moveToNext()) out.add(f(c))
        out
    }

    private fun q(s: String, vararg args: Any?): Cursor = sql.query(s, args)

    private fun longOrNull(c: Cursor, i: Int) = if (c.isNull(i)) null else c.getLong(i)

    suspend fun <T> write(block: () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = db
            db.runInTransaction<T> { block() }
        }
    }

    suspend fun <T> read(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    /** closes the database (restore); the next access opens it again */
    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            dbInstance?.close()
            dbInstance = null
        }
    }

    // ------------------------------------------------------------------ loading

    suspend fun reload() = withContext(Dispatchers.IO) {
        mutex.withLock { loadLocked() }
    }

    private fun loadLocked() {
        val folders = q("SELECT FolderId, Foldername, Folderpath, Foldercolor FROM Folders").rows {
            Folder(it.getLong(0), it.getString(1), it.getString(2), it.getInt(3))
        }
        val fmap = folders.associateBy { it.id }
        val songs = q("SELECT SongId, Artist, TitleUni FROM Songs").rows { SongKeyRow(it.getLong(0), it.getString(1), it.getString(2)) }
            .associateBy { it.id }
        val genres = HashMap<Long, MutableList<String>>()
        q("SELECT gf.FileId, g.Genre FROM GenresFiles gf JOIN Genres g ON g.GenreId = gf.GenreId ORDER BY gf.GenresFilesId").use { c ->
            while (c.moveToNext()) {
                val g = c.getString(1)
                if (g.isNotBlank()) genres.getOrPut(c.getLong(0)) { ArrayList() }.add(g)
            }
        }
        loadPlayInfos(null)
        val files = q(
            """SELECT f.FileId, f.SongId, s.Artist, s.TitleUni, f.TitleFix, f.Album, f.Track, f.Year, f.Duration, f.FolderId, f.Filename
               FROM Files f JOIN Songs s ON s.SongId = f.SongId""",
        ).rows { c ->
            Mp3(
                id = c.getLong(0), songId = c.getLong(1), artist = c.getString(2), titleUni = c.getString(3),
                titleFix = c.getString(4), album = c.getString(5), track = c.getInt(6), year = c.getInt(7),
                genres = genres[c.getLong(0)] ?: emptyList(), duration = c.getDouble(8), folder = fmap[c.getLong(9)],
                filename = c.getString(10), playInfo = playInfos[c.getLong(1)] ?: PlayInfo.NONE,
            )
        }
        val approved = q("SELECT FileId FROM ApprovedDuplicates").rows { it.getLong(0) }.toSet()
        _lib.value = Lib(folders, files, songs, approved, ++version)
    }

    private fun loadPlayInfos(songId: Long?) {
        val l = limit()
        val where = if (songId != null) "WHERE SongId = $songId" else ""
        if (songId == null) playInfos.clear() else playInfos.remove(songId)
        q(
            "SELECT SongId, MIN(Date), MAX(Date), COUNT(*), AVG(Percentage), SUM(Percentage > ?) FROM Playevents $where GROUP BY SongId",
            l,
        ).use { c ->
            while (c.moveToNext()) {
                val n = c.getInt(3)
                val est = ((c.getDouble(4) + 100.0 * c.getInt(5) / n) / 2).roundToInt()
                playInfos[c.getLong(0)] = PlayInfo(c.getLong(1), c.getLong(2), n, est)
            }
        }
    }

    /** recompute one song's play info and patch the snapshot (after play event changes) */
    private fun refreshSongLocked(songId: Long) {
        loadPlayInfos(songId)
        val p = playInfos[songId] ?: PlayInfo.NONE
        val old = _lib.value
        if (old.filesBySong[songId].isNullOrEmpty()) return
        val files = old.files.map { if (it.songId == songId) it.copy(playInfo = p) else it }
        _lib.value = Lib(old.folders, files, old.songs, old.approvedDuplicates, ++version)
    }

    fun playInfoOf(songId: Long): PlayInfo = playInfos[songId] ?: PlayInfo.NONE

    /** when the play-event limit setting changes */
    suspend fun limitChanged() = reload()

    // ------------------------------------------------------------------ folders

    suspend fun addFolder(name: String, path: String, color: Int): Long = write {
        sql.insert("Folders", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
            put("Foldername", name); put("Folderpath", path); put("Foldercolor", color)
        })
    }.also { reload() }

    suspend fun updateFolder(id: Long, name: String? = null, color: Int? = null, path: String? = null) = write {
        val cv = ContentValues()
        if (name != null) cv.put("Foldername", name)
        if (color != null && (color ushr 24) != 0) cv.put("Foldercolor", color)
        if (path != null) cv.put("Folderpath", path)
        if (cv.size() > 0) sql.update("Folders", SQLiteDatabase.CONFLICT_ABORT, cv, "FolderId = ?", arrayOf(id))
    }.also { reload() }

    suspend fun removeFolder(id: Long) = write {
        sql.delete("Folders", "FolderId = ?", arrayOf(id))
        deleteUnusedGenres()
    }.also { reload() }

    // ------------------------------------------------------------------ songs, genres

    private fun songId(artist: String, titleUni: String, create: Boolean): Long? {
        q("SELECT SongId FROM Songs WHERE Artist = ? AND TitleUni = ?", artist, titleUni).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        if (!create) return null
        return sql.insert("Songs", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
            put("Artist", artist); put("TitleUni", titleUni)
        })
    }

    private fun genreId(genre: String): Long {
        q("SELECT GenreId FROM Genres WHERE Genre = ?", genre).use { c -> if (c.moveToFirst()) return c.getLong(0) }
        return sql.insert("Genres", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply { put("Genre", genre) })
    }

    private fun setGenres(fileId: Long, genres: List<String>) {
        sql.delete("GenresFiles", "FileId = ?", arrayOf(fileId))
        for (g in Fmt.normaliseGenres(genres)) {
            sql.insert("GenresFiles", SQLiteDatabase.CONFLICT_IGNORE, ContentValues().apply {
                put("GenreId", genreId(g)); put("FileId", fileId)
            })
        }
    }

    private fun deleteUnusedGenres() {
        sql.execSQL("DELETE FROM Genres WHERE GenreId NOT IN (SELECT GenreId FROM GenresFiles)")
    }

    fun songIdOf(key: SongKey): Long? = _lib.value.songIdByKey[key]

    // ------------------------------------------------------------------ files

    /** inserts a file (creating song and genres); returns the new id */
    suspend fun insertFile(m: Mp3): Long = write { insertFileLocked(m) }.also { reload() }

    private fun insertFileLocked(m: Mp3): Long {
        val folder = m.folder ?: error("no folder")
        val sid = songId(m.artist, m.titleUni, true)!!
        val id = sql.insert("Files", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
            put("FolderId", folder.id); put("SongId", sid); put("Track", m.track); put("TitleFix", m.titleFix)
            put("Year", m.year); put("Album", m.album); put("Duration", m.duration); put("Filename", m.filename)
        })
        setGenres(id, m.genres)
        return id
    }

    /**
     * SPEC §9.5 step 7: updates the file's fields. If artist/titleUni changed the song changes:
     * renamed if the target does not exist, otherwise this file, the other files of the old song
     * and its play events move to the existing target song.
     */
    suspend fun updateFiles(changes: List<Mp3>) = write {
        for (m in changes) updateFileLocked(m)
        deleteUnusedGenres()
    }.also { reload() }

    private fun updateFileLocked(m: Mp3) {
        val oldSong = q("SELECT SongId FROM Files WHERE FileId = ?", m.id).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            ?: error("not in lib: ${m.fullPath}")
        val cur = q("SELECT Artist, TitleUni FROM Songs WHERE SongId = ?", oldSong).use { c ->
            c.moveToFirst(); c.getString(0) to c.getString(1)
        }
        var sid = oldSong
        if (cur.first != m.artist || cur.second != m.titleUni) {
            val target = songId(m.artist, m.titleUni, false)
            if (target == null || target == oldSong) {
                sql.update("Songs", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
                    put("Artist", m.artist); put("TitleUni", m.titleUni)
                }, "SongId = ?", arrayOf(oldSong))
            } else {
                sql.execSQL("UPDATE Files SET SongId = ? WHERE SongId = ?", arrayOf<Any?>(target, oldSong))
                sql.execSQL("UPDATE Playevents SET SongId = ? WHERE SongId = ?", arrayOf<Any?>(target, oldSong))
                sql.delete("Songs", "SongId = ?", arrayOf(oldSong))
                sid = target
            }
        }
        val cv = ContentValues().apply {
            put("SongId", sid); put("Track", m.track); put("TitleFix", m.titleFix); put("Year", m.year); put("Album", m.album)
            put("Duration", m.duration)
            if (m.folder != null) put("FolderId", m.folder.id)
            put("Filename", m.filename)
        }
        sql.update("Files", SQLiteDatabase.CONFLICT_ABORT, cv, "FileId = ?", arrayOf(m.id))
        setGenres(m.id, m.genres)
    }

    /** location change only (move, restructure) */
    suspend fun moveFile(id: Long, folder: Folder, filename: String) = write {
        sql.update("Files", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
            put("FolderId", folder.id); put("Filename", filename)
        }, "FileId = ?", arrayOf(id))
    }.also { reload() }

    suspend fun updateDuration(id: Long, duration: Double) {
        write { sql.execSQL("UPDATE Files SET Duration = ? WHERE FileId = ?", arrayOf<Any?>(duration, id)) }
        val old = _lib.value
        mutex.withLock {
            _lib.value = Lib(old.folders, old.files.map { if (it.id == id) it.copy(duration = duration) else it }, old.songs, old.approvedDuplicates, ++version)
        }
    }

    suspend fun deleteFiles(ids: Collection<Long>) = write {
        for (id in ids) sql.delete("Files", "FileId = ?", arrayOf(id))
        deleteUnusedGenres()
    }.also { reload() }

    // ------------------------------------------------------------------ play events

    fun playevents(songId: Long): List<Playevent> =
        q("SELECT PlayeventId, SongId, Date, Percentage FROM Playevents WHERE SongId = ? ORDER BY Date DESC", songId)
            .rows { Playevent(it.getLong(0), it.getLong(1), it.getLong(2), it.getInt(3)) }

    suspend fun insertPlayevent(artist: String, titleUni: String, date: Long, pct: Int): Long {
        var sid = 0L
        val id = write {
            sid = songId(artist, titleUni, true)!!
            sql.insert("Playevents", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
                put("SongId", sid); put("Date", date); put("Percentage", pct.coerceIn(1, 100))
            })
        }
        songChanged(sid)
        return id
    }

    suspend fun updatePlayevent(id: Long, pct: Int) {
        val sid = write {
            sql.execSQL("UPDATE Playevents SET Percentage = ? WHERE PlayeventId = ?", arrayOf<Any?>(pct.coerceIn(1, 100), id))
            songOfEvent(id)
        }
        if (sid != null) songChanged(sid)
    }

    suspend fun deletePlayevent(id: Long) {
        val sid = write {
            val s = songOfEvent(id)
            sql.delete("Playevents", "PlayeventId = ?", arrayOf(id))
            s
        }
        if (sid != null) songChanged(sid)
    }

    private fun songOfEvent(id: Long) = q("SELECT SongId FROM Playevents WHERE PlayeventId = ?", id).use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    private suspend fun songChanged(sid: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_lib.value.songs.containsKey(sid)) refreshSongLocked(sid) else loadLocked()
        }
    }

    /** all play events, oldest first (stats, SPEC §14.15) */
    fun allEvents(): List<com.ainasa.domain.Ev> =
        q("SELECT SongId, Date, Percentage FROM Playevents ORDER BY Date").rows { com.ainasa.domain.Ev(it.getLong(0), it.getLong(1), it.getInt(2)) }

    fun count(table: String): Int = q("SELECT COUNT(*) FROM $table").use { c -> c.moveToFirst(); c.getInt(0) }

    // ------------------------------------------------------------------ export / import (SPEC §15.2)

    data class SongWithEvents(val id: Long, val artist: String, val titleUni: String, val events: List<Pair<Long, Int>>)

    fun allSongsWithEvents(): List<SongWithEvents> {
        val ev = HashMap<Long, MutableList<Pair<Long, Int>>>()
        q("SELECT SongId, Date, Percentage FROM Playevents ORDER BY SongId, Date").use { c ->
            while (c.moveToNext()) ev.getOrPut(c.getLong(0)) { ArrayList() }.add(c.getLong(1) to c.getInt(2))
        }
        return q("SELECT SongId, Artist, TitleUni FROM Songs ORDER BY Artist, TitleUni").rows {
            SongWithEvents(it.getLong(0), it.getString(1), it.getString(2), ev[it.getLong(0)] ?: emptyList())
        }
    }

    class ImportResult(var songs: Int = 0, var events: Int = 0, var files: Int = 0, var skippedEvents: Int = 0)

    /** runs in one transaction; [onFolderError] decides whether to continue */
    suspend fun importLib(
        parsed: com.ainasa.domain.LibTxt.Parsed, clearEvents: Boolean, clearFiles: Boolean,
        progress: (Int, Int, String) -> Unit, cancelled: () -> Boolean,
    ): ImportResult {
        val r = ImportResult()
        write {
            if (clearEvents) sql.execSQL("DELETE FROM Playevents")
            if (clearFiles) sql.execSQL("DELETE FROM Files")
            val folders = HashMap<String, Long>()
            q("SELECT FolderId, Foldername FROM Folders").use { c -> while (c.moveToNext()) folders[c.getString(1).lowercase()] = c.getLong(0) }
            // folders were created by the caller beforehand (one by one, asking on errors); lines of missing folders are skipped
            for ((i, s) in parsed.songs.withIndex()) {
                if (cancelled()) throw kotlinx.coroutines.CancellationException("cancelled")
                if (i % 50 == 0) progress(i, parsed.songs.size, s.artist)
                val sid = songId(s.artist, s.titleUni, true)!!
                r.songs++
                for (fl in s.files) {
                    val fid = folders[fl.foldername.lowercase()] ?: continue
                    val exists = q("SELECT 1 FROM Files WHERE FolderId = ? AND Filename = ? COLLATE NOCASE", fid, fl.filename).use { it.moveToFirst() }
                    if (exists) continue
                    val clash = q("SELECT 1 FROM Files WHERE SongId = ? AND TitleFix = ? AND Album = ?", sid, fl.titleFix, fl.album).use { it.moveToFirst() }
                    if (clash) continue
                    val id = sql.insert("Files", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
                        put("FolderId", fid); put("SongId", sid); put("Track", fl.track); put("TitleFix", fl.titleFix)
                        put("Year", fl.year); put("Album", fl.album); put("Duration", fl.duration); put("Filename", fl.filename)
                    })
                    setGenres(id, fl.genres)
                    r.files++
                }
                val existing = q("SELECT Date FROM Playevents WHERE SongId = ?", sid).rows { it.getLong(0) }.toHashSet()
                for ((d, p) in s.events) {
                    if (!existing.add(d)) {
                        r.skippedEvents++; continue
                    }
                    sql.insert("Playevents", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
                        put("SongId", sid); put("Date", d); put("Percentage", p)
                    })
                    r.events++
                }
            }
            deleteUnusedGenres()
        }
        reload()
        return r
    }


    // ------------------------------------------------------------------ duplicates

    suspend fun approveDuplicates(ids: Collection<Long>) = write {
        for (id in ids) sql.insert("ApprovedDuplicates", SQLiteDatabase.CONFLICT_IGNORE, ContentValues().apply { put("FileId", id) })
    }.also { reload() }

    // ------------------------------------------------------------------ mixes

    fun mixNames(): List<String> = q("SELECT Name FROM Mixes ORDER BY Name COLLATE LOCALIZED").rows { it.getString(0) }

    fun mixes(): List<MixDef> = q("SELECT Name, Json FROM Mixes ORDER BY Name COLLATE LOCALIZED").rows {
        try {
            MixDef.fromJson(it.getString(1)).copy(name = it.getString(0))
        } catch (_: Exception) {
            MixDef(it.getString(0))
        }
    }

    fun mix(name: String): MixDef? = q("SELECT Json FROM Mixes WHERE Name = ? COLLATE NOCASE", name).use { c ->
        if (c.moveToFirst()) try {
            MixDef.fromJson(c.getString(0)).copy(name = name)
        } catch (_: Exception) {
            null
        } else null
    }

    suspend fun saveMix(m: MixDef) = write {
        val name = m.name ?: error("mix without name")
        sql.delete("Mixes", "Name = ? COLLATE NOCASE", arrayOf(name))
        sql.insert("Mixes", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply { put("Name", name); put("Json", m.toJson()) })
    }

    suspend fun renameMix(old: String, new: String) = write {
        val json = q("SELECT Json FROM Mixes WHERE Name = ? COLLATE NOCASE", old).use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: return@write
        val m = try { MixDef.fromJson(json) } catch (_: Exception) { MixDef() }
        sql.delete("Mixes", "Name = ? COLLATE NOCASE", arrayOf(new))
        sql.delete("Mixes", "Name = ? COLLATE NOCASE", arrayOf(old))
        sql.insert("Mixes", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply { put("Name", new); put("Json", m.copy(name = new).toJson()) })
    }

    suspend fun deleteMix(name: String) = write { sql.delete("Mixes", "Name = ? COLLATE NOCASE", arrayOf(name)) }
    suspend fun wipeMixes() = write { sql.delete("Mixes", null, null) }

    fun genreMixes(): List<Pair<String, Sorting>> = q("SELECT Name, Json FROM GenreMixes").rows {
        it.getString(0) to try { MixDef.json.decodeFromString(Sorting.serializer(), it.getString(1)) } catch (_: Exception) { Sorting() }
    }

    suspend fun seedGenreMixes(defaults: List<Pair<String, Sorting>>) = write {
        val have = q("SELECT COUNT(*) FROM GenreMixes").use { c -> c.moveToFirst(); c.getInt(0) }
        if (have == 0) for ((n, s) in defaults) sql.insert("GenreMixes", SQLiteDatabase.CONFLICT_IGNORE, ContentValues().apply {
            put("Name", n); put("Json", MixDef.json.encodeToString(Sorting.serializer(), s))
        })
    }

    // ------------------------------------------------------------------ bluetooth devices

    fun btDevices(): List<BtDevice> = q("SELECT Address, Json FROM BtDevices").rows {
        try { BtDevice.fromJson(it.getString(1)) } catch (_: Exception) { BtDevice(it.getString(0), it.getString(0)) }
    }.sortedBy { it.name.lowercase() }

    suspend fun saveBtDevice(d: BtDevice) = write {
        sql.insert("BtDevices", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply { put("Address", d.address); put("Json", d.toJson()) })
    }

    suspend fun deleteBtDevice(address: String) = write { sql.delete("BtDevices", "Address = ?", arrayOf(address)) }

    // ------------------------------------------------------------------ sleep log (SPEC §11.9)

    suspend fun sleepLogStart(start: Long): Long = write {
        sql.insert("SleepLog", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply { put("BedtimeStart", start) })
    }

    suspend fun sleepLogSet(id: Long, column: String, value: Any?) = write {
        val cv = ContentValues()
        when (value) {
            null -> cv.putNull(column)
            is Long -> cv.put(column, value)
            is String -> cv.put(column, value)
            else -> cv.put(column, value.toString())
        }
        sql.update("SleepLog", SQLiteDatabase.CONFLICT_ABORT, cv, "SleepLogId = ?", arrayOf(id))
    }

    fun sleepLog(): List<SleepStats.Night> =
        q("SELECT BedtimeStart, AsleepAt, AlarmAt, AwakeAt, EndReason FROM SleepLog ORDER BY COALESCE(AsleepAt, BedtimeStart) DESC").rows {
            SleepStats.Night(it.getLong(0), longOrNull(it, 1), longOrNull(it, 2), longOrNull(it, 3), if (it.isNull(4)) null else it.getString(4))
        }

    suspend fun importSleepLog(nights: List<SleepStats.Night>): Int = write {
        var n = 0
        for (x in nights) {
            val exists = q("SELECT 1 FROM SleepLog WHERE AsleepAt = ?", x.asleepAt ?: x.bedtimeStart).use { it.moveToFirst() }
            if (exists) continue
            sql.insert("SleepLog", SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply {
                put("BedtimeStart", x.bedtimeStart); x.asleepAt?.let { put("AsleepAt", it) }; x.awakeAt?.let { put("AwakeAt", it) }
                x.endReason?.let { put("EndReason", it) }
            })
            n++
        }
        n
    }

    /** what the database holds, for the full backup's info (SPEC §15.0) */
    suspend fun counts(): List<Pair<String, Int>> = read {
        listOf("folders" to "Folders", "songs" to "Songs", "files" to "Files", "play events" to "Playevents", "mixes" to "Mixes",
            "bluetooth devices" to "BtDevices", "nights" to "SleepLog")
            .map { (what, table) -> what to q("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) } }
    }

    /** consistent copy of the database (SPEC §15.1) */
    suspend fun backupTo(path: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            java.io.File(path).delete()
            sql.query("PRAGMA wal_checkpoint(FULL)").close()
            sql.execSQL("VACUUM INTO ?", arrayOf<Any?>(path))
        }
    }
}
