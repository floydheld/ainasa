package com.ainasa.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.ainasa.domain.Ticks
import java.io.File
import java.time.ZoneId

/** SPEC §5.3: accepting an enasa database (schema version 1 -> 2) */
object EnasaUpgrade {
    fun userVersion(file: File): Int = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    /**
     * Creates a new ainasa database [dstName] (in the app's database folder) from the enasa file [src].
     * On failure the new file is deleted and the exception is passed on.
     */
    fun upgrade(ctx: Context, src: File, dstName: String, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): String {
        ctx.deleteDatabase(dstName)
        val room = AinasaDb.open(ctx, dstName)
        val report = StringBuilder()
        try {
            val db = room.sql
            db.execSQL("PRAGMA foreign_keys=OFF")
            db.execSQL("ATTACH DATABASE ? AS old", arrayOf(src.path))
            fun count(s: String) = db.query(s).use { c -> c.moveToFirst(); c.getInt(0) }
            db.beginTransaction()
            try {
                val folders0 = count("SELECT COUNT(*) FROM old.Folders")
                db.execSQL(
                    """INSERT INTO Folders(FolderId, Foldername, Folderpath, Foldercolor)
                       SELECT FolderId, Foldername, CASE WHEN Folderpath LIKE '%/' THEN Folderpath ELSE Folderpath || '/' END, Foldercolor FROM old.Folders""",
                )
                val songs0 = count("SELECT COUNT(*) FROM old.Songs")
                db.execSQL("INSERT INTO Songs(SongId, Artist, TitleUni) SELECT SongId, Artist, TitleUni FROM old.Songs")
                db.execSQL("INSERT INTO Genres(GenreId, Genre) SELECT GenreId, Genre FROM old.Genres")
                val files0 = count("SELECT COUNT(*) FROM old.Files")
                db.execSQL(
                    """INSERT OR IGNORE INTO Files(FileId, FolderId, SongId, Track, TitleFix, Year, Album, Duration, Filename)
                       SELECT FileId, FolderId, SongId, Track, TitleFix, Year, Album, CAST(Duration AS REAL), Filename FROM old.Files
                       WHERE FolderId IN (SELECT FolderId FROM Folders) AND SongId IN (SELECT SongId FROM Songs)""",
                )
                val files1 = count("SELECT COUNT(*) FROM Files")
                val gf0 = count("SELECT COUNT(*) FROM old.GenresFiles")
                db.execSQL(
                    """INSERT OR IGNORE INTO GenresFiles(GenresFilesId, GenreId, FileId)
                       SELECT GenresFilesId, GenreId, FileId FROM old.GenresFiles
                       WHERE FileId IN (SELECT FileId FROM Files)
                         AND GenreId IN (SELECT GenreId FROM Genres WHERE TRIM(Genre) <> '')""",
                )
                val gf1 = count("SELECT COUNT(*) FROM GenresFiles")
                val g0 = count("SELECT COUNT(*) FROM Genres")
                db.execSQL("DELETE FROM Genres WHERE GenreId NOT IN (SELECT GenreId FROM GenresFiles)")
                val g1 = count("SELECT COUNT(*) FROM Genres")

                // play events: ticks (local time) -> UTC ms
                var ev0 = 0
                var evFuture = 0
                var evNoSong = 0
                var ev1 = 0
                val songIds = HashSet<Long>()
                db.query("SELECT SongId FROM Songs").use { c -> while (c.moveToNext()) songIds.add(c.getLong(0)) }
                val ins = db.compileStatement("INSERT INTO Playevents(PlayeventId, SongId, Date, Percentage) VALUES (?, ?, ?, ?)")
                db.query("SELECT PlayeventId, SongId, Date, Percentage FROM old.Playevents").use { c ->
                    while (c.moveToNext()) {
                        ev0++
                        val sid = c.getLong(1)
                        if (sid !in songIds) {
                            evNoSong++; continue
                        }
                        val ms = Ticks.toEpochMs(c.getLong(2), zone)
                        if (ms > now) {
                            evFuture++; continue
                        }
                        ins.clearBindings()
                        ins.bindLong(1, c.getLong(0))
                        ins.bindLong(2, sid)
                        ins.bindLong(3, ms)
                        ins.bindLong(4, c.getInt(3).coerceIn(1, 100).toLong())
                        ins.executeInsert()
                        ev1++
                    }
                }
                db.setTransactionSuccessful()
                report.append("folders: $folders0\n")
                report.append("songs: $songs0\n")
                report.append("files: $files1 of $files0\n")
                report.append("genres: $g1 of $g0\n")
                report.append("genre links: $gf1 of $gf0\n")
                report.append("playevents: $ev1 of $ev0")
                if (evFuture > 0) report.append("\nskipped $evFuture playevent(s) dated in the future")
                if (evNoSong > 0) report.append("\nskipped $evNoSong playevent(s) without song")
            } finally {
                db.endTransaction()
            }
            db.execSQL("DETACH DATABASE old")
            db.execSQL("PRAGMA foreign_keys=ON")
        } catch (e: Throwable) {
            room.close()
            ctx.deleteDatabase(dstName)
            throw e
        }
        room.close()
        return report.toString()
    }
}
