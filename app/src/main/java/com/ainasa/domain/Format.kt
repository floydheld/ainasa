package com.ainasa.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** SPEC §3.4 */
object Titles {
    val KEYWORDS = listOf(
        "feat.", "ft.", "featuring", "live", "cover", "edit", "mix", "rx", "rmx", "remix", "version",
        "remastered", "bonus track", "hidden track", "acoustic", "acoustique", "unplugged", "a capella",
        "(&", "(and", "(vs.", "(duplicate)",
    )

    fun split(title: String): Pair<String, String> {
        val t = title.trim()
        val i = t.lastIndexOf(" (")
        if (i >= 0 && t.endsWith(")")) {
            val fix = t.substring(i + 1)
            val lower = fix.lowercase()
            if (KEYWORDS.any { lower.contains(it) }) return t.substring(0, i).trim() to fix.trim()
        }
        return t to ""
    }

    fun join(titleUni: String, titleFix: String) = if (titleFix.isBlank()) titleUni else "$titleUni $titleFix"
}

/** SPEC §3.2 display strings */
object Fmt {
    const val NAMELESS_ALBUM = "<nameless album>"
    const val NO_GENRE = "<no genre>"

    fun genresJoined(g: List<String>) = g.joinToString("  ")
    fun splitGenres(s: String): List<String> = normaliseGenres(listOf(s))

    /** split at two spaces, trim, drop empties, de-duplicate case-insensitively (SPEC §4.2) */
    fun normaliseGenres(values: List<String>): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (v in values) for (p in v.split("  ")) {
            val t = p.trim()
            if (t.isNotEmpty() && seen.add(t.lowercase())) out.add(t)
        }
        return out
    }

    fun trackTitle(m: Mp3) = if (m.track == 0) m.title else "%02d.  %s".format(m.track, m.title)
    fun artistTitle(m: Mp3) = m.artist + " - " + m.title
    fun artistTrackTitle(m: Mp3) = m.artist + " - " + trackTitle(m)
    fun artistAlbum(m: Mp3) = m.artist + " - " + m.album.ifEmpty { NAMELESS_ALBUM }
    fun yearAlbum(year: Int, album: String) = when {
        year != 0 && album.isNotEmpty() -> "$year  $album"
        year != 0 -> "$year"
        else -> album
    }
    fun yearAlbum(m: Mp3) = yearAlbum(m.year, m.album)
    fun genreWP(m: Mp3) = if (m.genres.isEmpty()) NO_GENRE else "[ " + genresJoined(m.genres) + " ]"
    fun genreMain(m: Mp3) = if (m.genres.isEmpty()) NO_GENRE else "[" + genresJoined(m.genres) + "]"
    fun fullPathShort(m: Mp3) = (m.folder?.name ?: "") + ":/" + m.filename

    fun durationStr(seconds: Double): String {
        if (seconds.isNaN() || seconds < 0) return "0:00"
        val min = floor(seconds / 60).toLong()
        val sec = (seconds.roundToLong()) % 60
        return "%d:%02d".format(min, sec)
    }

    fun ldStr(p: PlayInfo, now: Long) = if (p.playCount == 0) "never played" else "loaded " + rel(p.loadDate, now)
    fun pdStr(p: PlayInfo, now: Long) = if (p.playCount == 0) "" else "played " + rel(p.playDate, now)
    fun pcStr(p: PlayInfo) = if (p.playCount == 0) "" else "${p.playCount}x  ${p.esteem}%"

    /** the three lines above as one, for short windows (SPEC §14.3a) */
    fun statsLine(p: PlayInfo, now: Long) =
        if (p.playCount == 0) "never played" else "loaded ${rel(p.loadDate, now, false)}, played ${rel(p.playDate, now, false)}, ${p.playCount}x ${p.esteem}%"

    /** relative time (SPEC §3.2), as enasa's timeSpanToString */
    fun rel(time: Long, now: Long, withFix: Boolean = true): String = span(time - now, withFix)

    fun span(diffMs: Long, withFix: Boolean = true): String {
        var t = diffMs
        var prefix = ""
        var postfix = ""
        if (t < 0) {
            t = -t
            if (withFix) postfix = " ago"
        } else if (withFix) prefix = "in "
        val dayMs = 86_400_000L
        var days = t / dayMs
        val y = days / 365
        days -= y * 365
        val mo = days / 30
        days -= mo * 30
        val d = days
        val h = (t % dayMs) / 3_600_000L
        val mi = (t % 3_600_000L) / 60_000L
        val str = when {
            y > 0 && mo > 0 -> "${y}y ${mo}m"
            y > 0 -> "${y}y"
            mo > 0 && d > 0 -> "${mo}m ${d}d"
            mo > 0 -> "${mo}m"
            d > 0 && h > 0 -> "${d}d ${h}h"
            d > 0 -> "${d}d"
            h > 0 && mi > 0 -> "${h}h ${mi}m"
            h > 0 -> "${h}h"
            mi > 0 -> "${mi}m"
            !withFix -> "now"
            else -> "seconds"
        }
        return prefix + str + postfix
    }

    fun rough(diffMs: Long, withFix: Boolean = true): String {
        var t = diffMs
        var prefix = ""
        var postfix = ""
        if (t < 0) {
            t = -t
            if (withFix) postfix = " ago"
        } else if (withFix) prefix = "in "
        val days = t / 86_400_000.0
        val years = days / 365
        val months = days / 30
        val hours = t / 3_600_000.0
        val minutes = t / 60_000.0
        val str = when {
            years >= 1.5 -> "${years.roundToInt()} years"
            years >= 1 -> "one year"
            months >= 1.5 -> "${months.roundToInt()} months"
            months >= 1 -> "one month"
            days > 1.5 -> "${days.roundToInt()} days"
            days >= 1 -> "one day"
            hours > 1.5 -> "${hours.roundToInt()} hours"
            hours >= 1 -> "one hour"
            minutes > 1.5 -> "${minutes.roundToInt()} minutes"
            minutes >= 1 -> "one minute"
            !withFix -> "now"
            else -> "seconds"
        }
        return prefix + str + postfix
    }

    /** h:mm for durations in minutes */
    fun hmm(minutes: Int): String = "%d:%02d".format(minutes / 60, minutes % 60)

    private val dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    fun dateTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String = dtf.format(Instant.ofEpochMilli(ms).atZone(zone))

    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm_")
    fun fileStamp(ms: Long = System.currentTimeMillis()): String = stamp.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun plural(n: Int, word: String) = if (n == 1) "$n $word" else "$n ${word}s"
}
