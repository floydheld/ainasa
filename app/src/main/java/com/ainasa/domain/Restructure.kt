package com.ainasa.domain

import java.time.LocalDateTime
import java.time.ZoneId

/** SPEC §9.8 naming rule [2015] */
object Restructure {
    private val BAD = charArrayOf('/', ':', '*', '?', '"', '\\', '<', '>', '|')

    fun clean(x: String): String {
        val sb = StringBuilder(x.length)
        for (c in x) sb.append(if (c in BAD) ' ' else c)
        return sb.toString().trim()
    }

    /**
     * relative target path. Counts are numbers of files in the whole database with that
     * artist+album / artist / album.
     */
    fun target(m: Mp3, ext: String, artistAlbumCount: Int, artistCount: Int, albumCount: Int): String {
        val e = ext.lowercase().let { if (it.startsWith(".")) it else ".$it" }
        val artist = clean(m.artist)
        val album = clean(m.album)
        val title = clean(m.title)
        val track = if (m.track != 0) "%02d".format(m.track) else ""
        val year = if (m.year != 0) clean(m.year.toString()) else ""
        fun opt(s: String, sep: String = " - ") = if (s.isEmpty()) "" else s + sep
        return when {
            artistAlbumCount >= 4 ->
                if (album.isEmpty()) "$artist/$title$e"
                else "$artist/${opt(year)}$album/${opt(track)}$title$e"
            artistCount >= 4 ->
                "$artist/" + (if (album.isEmpty()) "" else "$album - ${opt(track)}") + "$title$e"
            albumCount >= 4 ->
                if (album.isEmpty()) "various artists/loose tracks/$artist - $title$e"
                else "various artists/$album/$artist - ${opt(track)}$title$e"
            else -> "various artists/loose tracks/$artist - " + (if (album.isEmpty()) "" else "$album - ${opt(track)}") + "$title$e"
        }
    }

    fun extension(filename: String): String {
        val i = filename.lastIndexOf('.')
        val s = filename.lastIndexOf('/')
        return if (i > s && i >= 0) filename.substring(i).lowercase() else ""
    }
}

/** SPEC §5.3 .NET ticks (local wall-clock time) -> UTC epoch ms */
object Ticks {
    const val TICKS_AT_EPOCH = 621_355_968_000_000_000L

    fun toEpochMs(ticks: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val local = LocalDateTime.of(1970, 1, 1, 0, 0).plusNanos((ticks - TICKS_AT_EPOCH) % 10_000_000L * 100)
            .plusSeconds((ticks - TICKS_AT_EPOCH) / 10_000_000L)
        // atZone: in an overlap the earlier offset is used, in a gap the time is moved forward by the gap
        return local.atZone(zone).toInstant().toEpochMilli()
    }
}
