package com.ainasa.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** one row of the Playevents table */
class Ev(val songId: Long, val date: Long, val pct: Int)

/**
 * SPEC §14.14 / §14.15: figures computed from play events. Pure; a "play" is an event of at least
 * the play-event limit, a "skip" one below it.
 */
object EventStats {
    const val DAY = 86_400_000L

    /** per-song summary; [events] sorted by date */
    class Song(val songId: Long, val events: List<Ev>, private val limit: Int) {
        val count = events.size
        val plays = events.count { it.pct >= limit }
        val skips = count - plays
        val first = events.first().date
        val last = events.last().date

        /** same formula as the play info (SPEC §3.6): mean of the average % and the share above the limit */
        val esteem = ((events.sumOf { it.pct }.toDouble() / count + 100.0 * events.count { it.pct > limit } / count) / 2).roundToInt()

        /** the longest pause between two events that ended with a play: (gap, date of the comeback) */
        val comeback: Pair<Long, Long>? = events.zipWithNext().filter { (_, b) -> b.pct >= limit }
            .maxByOrNull { (a, b) -> b.date - a.date }?.let { (a, b) -> (b.date - a.date) to b.date }

        fun playsSince(t: Long) = events.count { it.date >= t && it.pct >= limit }

        /** most plays on one calendar day */
        fun bestDay(zone: ZoneId): Pair<LocalDate, Int>? = events.filter { it.pct >= limit }
            .groupingBy { day(it.date, zone) }.eachCount().maxByOrNull { it.value }?.toPair()
    }

    fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun songs(events: List<Ev>, limit: Int): List<Song> =
        events.groupBy { it.songId }.map { (id, l) -> Song(id, l.sortedBy { it.date }, limit) }

    /** a highlighted song: its id and what is outstanding about it */
    class Row(val songId: Long, val value: String)

    class Highlight(val title: String, val rows: List<Row>)

    /** the outstanding songs (SPEC §14.15), [n] per category; empty categories are left out */
    fun highlights(songs: List<Song>, now: Long, zone: ZoneId = ZoneId.systemDefault(), n: Int = 5): List<Highlight> {
        val out = ArrayList<Highlight>()
        fun add(title: String, rows: List<Row>) {
            if (rows.isNotEmpty()) out.add(Highlight(title, rows))
        }
        fun ago(t: Long) = Fmt.rough(t - now)
        add("most played", songs.filter { it.plays > 0 }.sortedByDescending { it.plays }.take(n).map { Row(it.songId, "${it.plays}x") })
        val month = now - 30 * DAY
        add(
            "most played in the last 30 days",
            songs.map { it to it.playsSince(month) }.filter { it.second >= 2 }.sortedByDescending { it.second }.take(n)
                .map { Row(it.first.songId, "${it.second}x") },
        )
        // songs played a lot that have not come up for a long time
        val loved = songs.map { it.plays }.filter { it > 0 }.sorted()
        val bar = maxOf(5, loved.getOrElse((loved.size * 0.9).toInt()) { 5 })
        add(
            "forgotten favourites",
            songs.filter { it.plays >= bar && now - it.last > 90 * DAY }.sortedBy { it.last }.take(n)
                .map { Row(it.songId, "${it.plays}x, last ${ago(it.last)}") },
        )
        add(
            "most often played on one day",
            songs.mapNotNull { s -> s.bestDay(zone)?.let { s to it } }.filter { it.second.second >= 3 }
                .sortedByDescending { it.second.second }.take(n).map { (s, d) -> Row(s.songId, "${d.second}x on ${d.first}") },
        )
        add(
            "longest loyalty",
            songs.filter { it.plays >= 3 }.sortedByDescending { it.last - it.first }.take(n)
                .map { Row(it.songId, "${Fmt.rough(it.last - it.first, false)}, ${it.plays}x") },
        )
        add(
            "biggest comebacks",
            songs.mapNotNull { s -> s.comeback?.let { s to it } }.filter { it.second.first >= 180 * DAY }
                .sortedByDescending { it.second.first }.take(n)
                .map { (s, c) -> Row(s.songId, "back after ${Fmt.rough(c.first, false)}, ${ago(c.second)}") },
        )
        add("most skipped", songs.filter { it.skips > 0 }.sortedByDescending { it.skips }.take(n).map { Row(it.songId, "${it.skips} skips") })
        add(
            "skipped most often (5+ events)",
            songs.filter { it.count >= 5 && it.skips > 0 }.sortedWith(compareByDescending<Song> { it.skips.toDouble() / it.count }.thenByDescending { it.count })
                .take(n).map { Row(it.songId, "${it.skips * 100 / it.count}% of ${it.count}") },
        )
        val rated = songs.filter { it.count >= 5 }
        add("highest esteem (5+ events)", rated.sortedWith(compareByDescending<Song> { it.esteem }.thenByDescending { it.count }).take(n).map { Row(it.songId, "${it.esteem}%, ${it.count}x") })
        add("lowest esteem (5+ events)", rated.sortedWith(compareBy<Song> { it.esteem }.thenByDescending { it.count }).take(n).map { Row(it.songId, "${it.esteem}%, ${it.count}x") })
        return out
    }

    /** the time between each event and the one before it (the first has none) */
    fun gaps(dates: List<Long>): List<Long> = dates.sorted().zipWithNext { a, b -> b - a }

    /** events per calendar day */
    fun perDay(events: List<Ev>, zone: ZoneId): Map<LocalDate, Int> = events.groupingBy { day(it.date, zone) }.eachCount()

    /**
     * weekday × hour: [0] = events, [1] = skips, indexed [dayOfWeek-1][hour] (Monday first)
     */
    fun clock(events: List<Ev>, limit: Int, zone: ZoneId): Array<Array<IntArray>> {
        val ev = Array(7) { IntArray(24) }
        val sk = Array(7) { IntArray(24) }
        for (e in events) {
            val t = Instant.ofEpochMilli(e.date).atZone(zone)
            val d = t.dayOfWeek.value - 1
            ev[d][t.hour]++
            if (e.pct < limit) sk[d][t.hour]++
        }
        return arrayOf(ev, sk)
    }

    /**
     * thresholds for [levels] shading steps of counts > 0, at quantiles, so that a few extreme
     * days do not wash everything else out (see [level])
     */
    fun levels(counts: Collection<Int>, levels: Int = 4): IntArray {
        val v = counts.filter { it > 0 }.sorted()
        if (v.isEmpty()) return IntArray(levels - 1) { Int.MAX_VALUE }
        return IntArray(levels - 1) { i -> v[((i + 1) * v.size / levels).coerceAtMost(v.size - 1)] }
    }

    /** shading level 0 (none) … [IntArray.size] + 1 for a count */
    fun level(count: Int, thresholds: IntArray): Int = if (count <= 0) 0 else 1 + thresholds.count { count > it }
}
