package com.ainasa.domain

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * SPEC §10.6: a full album (loose songs and nameless albums are left out) with figures made from the
 * play events of its songs. [events] are the album's events, oldest first.
 */
class AlbumStat(
    val row: Queries.AlbumRow,
    /** in album order (year, album, track, title) */
    val files: List<Mp3>,
    val events: List<Ev>,
    /** distinct songs (a song with two files counts once) */
    val songs: Int,
    /** songs played at least once (an event of at least the play-event limit) */
    val heard: Int,
    /** the first event of any of its songs ("loaded"); 0 = never played */
    val loadDate: Long,
    /** the last play of any of its songs; 0 = none */
    val playDate: Long,
    /** plays (events ≥ limit) of all its songs */
    val plays: Int,
    /**
     * the median of its songs' esteems (§3.6), of the songs with events: a song heard very often
     * does not decide it; 0 without events
     */
    val esteem: Int,
    /** plays of its typical song: the median of its songs' plays, never-played songs included */
    val perSong: Double,
    /** its runs (see [Albums.runs]) of 3+ songs roughly in track order, oldest first */
    val runs: List<List<Ev>>,
    /** the times it was listened to as an album: start of each run with 60 % of its songs (see [Albums.isListen]) */
    val listens: List<Long>,
    /** lowercase genre → share of its files that have it */
    val genres: Map<String, Double>,
    /** genre names as spelled in the files */
    val genreNames: Map<String, String>,
    /** the song with most plays and its plays */
    val topSong: Pair<Mp3, Int>?,
    val duration: Double,
) {
    val key: String get() = row.artist.lowercase() + "\u0000" + row.album.lowercase()
    val artistText: String get() = row.artist.ifEmpty { "compilation" }
    val title: String get() = if (row.artist.isEmpty()) row.album else "${row.artist} - ${row.album}"
    val origin: String get() = "album: $title"
    val selector: Selector get() = row.selector

    val played: Boolean get() = events.isNotEmpty()

    /** the main genres, most common first */
    fun topGenres(n: Int = 3): List<String> =
        genres.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }).take(n).map { genreNames[it.key] ?: it.key }

    fun contains(m: Mp3) = files.any { it.id == m.id }
}

/** a group of proposed albums with why each one is proposed */
class Proposal(val title: String, val note: String?, val items: List<Pair<AlbumStat, String>>)

/** SPEC §10.6 album mixes: statistics, ranking and proposals */
object Albums {
    const val DAY = EventStats.DAY
    private const val HOUR = 3_600_000L

    /** an album's songs closer than this follow each other in a run */
    const val SESSION_GAP = 30 * 60_000L

    /** other songs a run may have inside it (one added in the middle) */
    const val MAX_OTHERS = 1

    /** the full albums of [folders] (SPEC §5.4 heuristic, with a name) and their figures */
    fun build(lib: Lib, folders: Collection<String>, events: List<Ev>, limit: Int): List<AlbumStat> {
        val bySong = events.groupBy { it.songId }
        val groups = Queries.albumGroups(lib, folders)
            .filter { (r, _) -> r.album.isNotEmpty() && Queries.isFullAlbum(r.fileCount, r.maxTrack) }
            .map { (r, fs) -> r to fs.sortedWith(Queries.albumOrder) }
        // the albums each song is on (a song can be on an album and a compilation)
        val albumsOf = HashMap<Long, IntArray>()
        for ((i, g) in groups.withIndex()) for (id in g.second.map { it.songId }.distinct()) {
            albumsOf[id] = (albumsOf[id] ?: IntArray(0)) + i
        }
        val runs = runs(events) { albumsOf[it] }
        return groups.mapIndexed { i, (r, fs) -> stat(r, fs, bySong, limit, runs[i].orEmpty()) }
    }

    /** [runs] are the album's runs in the stream of all play events (see [runs]) */
    fun stat(row: Queries.AlbumRow, files: List<Mp3>, bySong: Map<Long, List<Ev>>, limit: Int, runs: List<List<Ev>>): AlbumStat {
        val songIds = files.map { it.songId }.distinct()
        val trackOf = HashMap<Long, Int>()
        for (m in files) trackOf[m.songId] = minOf(trackOf[m.songId] ?: Int.MAX_VALUE, m.track)
        val ordered = runs.filter { r -> inOrder(r.map { trackOf[it.songId] ?: 0 }) }
        val evs = songIds.flatMap { bySong[it].orEmpty() }.sortedBy { it.date }
        val playsBySong = songIds.associateWith { id -> bySong[id].orEmpty().count { it.pct >= limit } }
        val genreCount = HashMap<String, Int>()
        val names = HashMap<String, String>()
        for (m in files) for (gn in m.genres) {
            val k = gn.lowercase()
            names.putIfAbsent(k, gn)
            genreCount[k] = (genreCount[k] ?: 0) + 1
        }
        val top = playsBySong.maxByOrNull { it.value }?.takeIf { it.value > 0 }
        return AlbumStat(
            row, files, evs, songIds.size,
            heard = playsBySong.count { it.value > 0 },
            loadDate = evs.firstOrNull()?.date ?: 0,
            playDate = evs.lastOrNull { it.pct >= limit }?.date ?: 0,
            plays = playsBySong.values.sum(),
            esteem = esteem(songIds.map { id -> bySong[id].orEmpty() }, limit),
            perSong = median(playsBySong.values.map { it.toDouble() }),
            runs = ordered,
            listens = ordered.filter { isListen(it, songIds.size) }.map { it.first().date },
            genres = genreCount.mapValues { it.value.toDouble() / files.size },
            genreNames = names,
            topSong = top?.let { (id, n) -> files.first { it.songId == id } to n },
            duration = files.distinctBy { it.songId }.sumOf { it.duration },
        )
    }

    /** the median of the songs' esteems, songs without events left out; 0 if none has events */
    fun esteem(eventsPerSong: List<List<Ev>>, limit: Int): Int {
        val e = eventsPerSong.filter { it.isNotEmpty() }.map { l -> Esteem.compute(l.map { it.pct }, limit).toDouble() }
        return if (e.isEmpty()) 0 else median(e).roundToInt()
    }

    /** the middle value; of an even number the mean of the two middle ones; 0 for none */
    fun median(v: List<Double>): Double {
        if (v.isEmpty()) return 0.0
        val s = v.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }

    /**
     * the runs of each album: its songs played one after the other in the stream of all play events
     * (oldest first), less than [SESSION_GAP] apart, with at most [MAX_OTHERS] other song inside.
     * Only runs of 3+ different songs are kept. [albumsOf] gives the albums (indexes) a song is on.
     */
    fun runs(events: List<Ev>, albumsOf: (Long) -> IntArray?): Map<Int, List<List<Ev>>> {
        class Open(val events: ArrayList<Ev>, var last: Long, var others: Int)
        val open = HashMap<Int, Open>()
        val out = HashMap<Int, MutableList<List<Ev>>>()
        fun close(a: Int) {
            val o = open.remove(a) ?: return
            if (o.events.map { it.songId }.distinct().size >= 3) out.getOrPut(a) { ArrayList() }.add(o.events)
        }
        for (e in events) {
            val mine = albumsOf(e.songId)
            if (open.isNotEmpty()) for (a in open.keys.toList()) {
                val o = open.getValue(a)
                when {
                    e.date - o.last > SESSION_GAP -> close(a)
                    mine != null && a in mine -> { o.events.add(e); o.last = e.date }
                    ++o.others > MAX_OTHERS -> close(a)
                }
            }
            if (mine != null) for (a in mine) if (a !in open) open[a] = Open(arrayListOf(e), e.date, 0)
        }
        for (a in open.keys.toList()) close(a)
        return out
    }

    /**
     * roughly in track order: at least 80 % of the songs of a run in rising track order (the longest
     * such sequence), so skipping and jumping ahead are fine, shuffling is not
     */
    fun inOrder(tracks: List<Int>): Boolean {
        if (tracks.isEmpty()) return false
        // longest non-decreasing subsequence, O(n log n)
        val tails = ArrayList<Int>()
        for (t in tracks) {
            var lo = 0
            var hi = tails.size
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (tails[mid] <= t) lo = mid + 1 else hi = mid
            }
            if (lo == tails.size) tails.add(t) else tails[lo] = t
        }
        return tails.size >= ceil(tracks.size * 0.8 - 1e-9)
    }

    /** songs needed for a run to count as listening to the album */
    fun listenSongs(songs: Int) = maxOf(3, ceil(songs * 0.6).toInt())

    /** listened to as an album: a run (in order) in which at least 60 % of its songs (at least 3) came up */
    fun isListen(run: List<Ev>, songs: Int) = run.map { it.songId }.distinct().size >= listenSongs(songs)

    // ------------------------------------------------------------------ ranking (§10.2 for albums)

    class Ranked(val album: AlbumStat, val ranking: Double)

    /**
     * the albums by the sorting of a mix (SPEC §10.2 table) applied to the album figures: load date =
     * first heard, play date = last played, play count = plays per song, esteem. [rnd] gives each album
     * its random number (kept while the screen is open, so the order does not jump).
     */
    fun rank(albums: List<AlbumStat>, s: Sorting, rnd: (AlbumStat) -> Double): List<Ranked> {
        if (albums.isEmpty()) return emptyList()
        val loads = albums.map { it.loadDate }.filter { it != 0L }
        val plays = albums.map { it.playDate }.filter { it != 0L }
        val minLoad = loads.minOrNull()?.minus(1)?.toDouble()
        val maxLoad = loads.maxOrNull()?.plus(1)?.toDouble()
        val minPlay = plays.minOrNull()?.minus(1)?.toDouble()
        val maxPlay = plays.maxOrNull()?.plus(1)?.toDouble()
        val minCount = albums.minOf { it.perSong }
        val maxCount = albums.maxOf { it.perSong } + 1
        val minEst = albums.minOf { it.esteem }.toDouble()
        val maxEst = albums.maxOf { it.esteem } + 1.0
        val f = MixEngine.Companion
        val ranked = albums.map { a ->
            val never = !a.played
            val fLoad = f.factor(s.sortByLoadDate, minLoad, maxLoad, a.loadDate.toDouble(), never, 1.0, 0.0)
            val fPlay = f.factor(s.sortByPlayDate, minPlay, maxPlay, a.playDate.toDouble(), a.playDate == 0L, 0.0, 1.0)
            val fCount = f.factor(s.sortByPlayCount, minCount, maxCount, a.perSong, never, 0.0, 1.0)
            val fEst = f.factor(s.sortByEsteem, minEst, maxEst, a.esteem.toDouble(), a.esteem == 0, 1.0, 0.0)
            val r = s.sortRandomly
            val fRnd = if (r == 0.0) 1.0 else 1 - r + rnd(a) * r
            Ranked(a, fLoad * fPlay * fCount * fEst * fRnd)
        }
        val order = compareByDescending<Ranked> { it.ranking }
            .then(Comparator { a, b -> Queries.textOrder.compare(a.album.row.artist, b.album.row.artist) })
            .thenBy { it.album.row.firstYear }
            .then(Comparator { a, b -> Queries.textOrder.compare(a.album.row.album, b.album.row.album) })
        return ranked.sortedWith(order)
    }

    /** share of the album's files that have one of [genres] */
    fun genreShare(a: AlbumStat, genres: Collection<String>): Double {
        val g = genres.map { it.lowercase() }.toSet()
        return a.files.count { m -> m.genres.any { it.lowercase() in g } }.toDouble() / a.files.size
    }

    /** a genre choice keeps the albums of which at least a third has one of its genres */
    const val GENRE_SHARE = 1.0 / 3

    // ------------------------------------------------------------------ proposals

    /** the part of the day an hour belongs to: name and hours [from, to) */
    fun partOfDay(hour: Int): Triple<String, Int, Int> = when (hour) {
        in 5..7 -> Triple("early morning", 5, 8)
        in 8..11 -> Triple("morning", 8, 12)
        in 12..13 -> Triple("midday", 12, 14)
        in 14..17 -> Triple("afternoon", 14, 18)
        in 18..21 -> Triple("evening", 18, 22)
        in 22..23 -> Triple("late evening", 22, 24)
        else -> Triple("night", 0, 5)
    }

    private fun weekend(t: ZonedDateTime) = t.dayOfWeek.value >= 6

    /** distance of two days of the year, across the turn of the year */
    private fun dayDistance(a: Int, b: Int): Int = abs(a - b).let { min(it, 365 - it) }

    private fun pct(d: Double) = (d * 100).roundToInt()

    private fun times(n: Int) = if (n == 1) "once" else "${n}x"

    private fun fmt1(d: Double) = if (d >= 10) "${d.roundToInt()}" else "%.1f".format(java.util.Locale.ROOT, d)

    private fun ago(t: Long, now: Long) = Fmt.rough(t - now)

    private fun cosine(a: Map<String, Double>, b: Map<String, Double>): Double {
        val dot = a.entries.sumOf { (k, v) -> v * (b[k] ?: 0.0) }
        val na = sqrt(a.values.sumOf { it * it })
        val nb = sqrt(b.values.sumOf { it * it })
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / (na * nb)
    }

    private fun bracket(gs: List<String>) = gs.joinToString(" ") { "[$it]" }

    /**
     * proposals (SPEC §10.6), each album at most once, [n] per group; [current] is the song playing
     */
    fun proposals(
        albums: List<AlbumStat>, allEvents: List<Ev>, lib: Lib, limit: Int, now: Long, zone: ZoneId,
        current: Mp3?, n: Int = 3,
    ): List<Proposal> {
        val used = HashSet<String>()
        val out = ArrayList<Proposal>()
        val nowZ = Instant.ofEpochMilli(now).atZone(zone)
        val currentAlbum = current?.let { c -> albums.firstOrNull { it.contains(c) } }

        // the calendar of each event, worked out once (year, day of the year, hour, weekend), packed
        val cals = java.util.IdentityHashMap<Ev, Int>(allEvents.size)
        fun cal(e: Ev): Int = cals.getOrPut(e) {
            val z = Instant.ofEpochMilli(e.date).atZone(zone)
            z.year * 1_000_000 + z.dayOfYear * 1000 + z.hour * 10 + if (weekend(z)) 1 else 0
        }
        fun yearOf(e: Ev) = cal(e) / 1_000_000
        fun doyOf(e: Ev) = cal(e) / 1000 % 1000
        fun hourOf(e: Ev) = cal(e) / 10 % 100
        fun weekendOf(e: Ev) = cal(e) % 10 == 1

        /** takes the first [n] candidates not shown yet */
        fun add(title: String, note: String?, cands: List<Pair<AlbumStat, String>>) {
            val free = cands.filter { it.first.key !in used && it.first !== currentAlbum }
            if (free.isEmpty()) return
            val pick = free.take(n)
            pick.forEach { used.add(it.first.key) }
            out.add(Proposal(title, note, pick))
        }

        // 1. started lately (in track order) and left before the end
        run {
            val c = albums.mapNotNull { a ->
                val last = a.runs.lastOrNull() ?: return@mapNotNull null
                val heard = last.map { it.songId }.distinct().size
                val end = last.last().date
                if (now - end > 10 * DAY || now - end < HOUR || heard < 3 || heard >= a.songs * 0.75) return@mapNotNull null
                Triple(a, end, "started ${ago(last.first().date, now)}, ${a.songs - heard} of ${a.songs} songs still to hear")
            }.sortedByDescending { it.second }.map { it.first to it.third }
            add("unfinished", null, c)
        }

        // 2. the genres of the moment: genres of what was played in the last three hours and of the current song
        run {
            val wanted = HashMap<String, Double>()
            val names = HashMap<String, String>()
            fun addGenres(m: Mp3?, w: Double) {
                for (gn in m?.genres.orEmpty()) {
                    names.putIfAbsent(gn.lowercase(), gn)
                    wanted[gn.lowercase()] = (wanted[gn.lowercase()] ?: 0.0) + w
                }
            }
            val recent = allEvents.filter { it.date > now - 3 * HOUR && it.pct >= 50 }
            for (e in recent) addGenres(lib.filesBySong[e.songId]?.firstOrNull(), 1.0)
            addGenres(current, 2.0)
            if (wanted.isEmpty()) return@run
            val top = wanted.entries.sortedByDescending { it.value }.take(3).map { names[it.key] ?: it.key }
            val c = albums.map { it to cosine(wanted, it.genres) }.filter { it.second >= 0.5 }
                .sortedWith(compareByDescending<Pair<AlbumStat, Double>> { it.second }.thenByDescending { it.first.esteem })
                .map { (a, s) -> a to "fits ${pct(s)}%: ${bracket(a.topGenres())}" }
            add(if (recent.isEmpty()) "genres of the current song" else "genres of the last hours", bracket(top), c)
        }

        // 3. the time of the day and week: albums played more than usual at this part of the day
        run {
            val (part, from, to) = partOfDay(nowZ.hour)
            val we = weekend(nowZ)
            fun inWindow(e: Ev) = weekendOf(e) == we && hourOf(e) in from until to
            val plays = allEvents.filter { it.pct >= limit }
            if (plays.isEmpty()) return@run
            val usual = plays.count { inWindow(it) }.toDouble() / plays.size
            if (usual == 0.0) return@run
            val dayWord = if (we) "weekend" else "weekday"
            val c = albums.mapNotNull { a ->
                val ap = a.events.filter { it.pct >= limit }
                if (ap.size < 6) return@mapNotNull null
                val inW = ap.count { inWindow(it) }
                val share = inW.toDouble() / ap.size
                val lift = share / usual
                if (inW < 3 || lift < 1.5) return@mapNotNull null
                Triple(a, lift * ln(1.0 + inW), "${pct(share)}% of its plays on $dayWord ${part}s, all music ${pct(usual)}%")
            }.sortedByDescending { it.second }.map { it.first to it.third }
            val dayName = nowZ.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
            add("for a $dayName $part", null, c)
        }

        // 4. the time of the year: albums that come back in this season, in other years
        run {
            val doy = nowZ.dayOfYear
            val year = nowZ.year
            fun inSeason(e: Ev) = yearOf(e) < year && e.date < now - 60 * DAY && dayDistance(doyOf(e), doy) <= 14
            val old = allEvents.filter { it.pct >= limit && yearOf(it) < year }
            if (old.isEmpty()) return@run
            val usual = old.count { inSeason(it) }.toDouble() / old.size
            if (usual == 0.0) return@run
            val c = albums.mapNotNull { a ->
                val ap = a.events.filter { it.pct >= limit && yearOf(it) < year }
                if (ap.isEmpty()) return@mapNotNull null
                val inS = ap.filter { inSeason(it) }
                val years = inS.map { yearOf(it) }.distinct().sorted()
                val lift = inS.size.toDouble() / ap.size / usual
                if (years.size < 2 && !(inS.size >= 4 && lift >= 2)) return@mapNotNull null
                if (lift < 1.2) return@mapNotNull null
                val ys = if (years.size <= 4) years.joinToString(", ") else years.take(2).joinToString(", ") + " … " + years.last()
                Triple(a, years.size * lift, "played around this time in $ys")
            }.sortedByDescending { it.second }.map { it.first to it.third }
            val month = nowZ.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
            val when_ = when (nowZ.dayOfMonth) { in 1..10 -> "early"; in 11..20 -> "mid"; else -> "late" }
            add("for $when_ $month", "in other years", c)
        }

        // 5. one song known by heart, the rest of the album hardly heard
        run {
            val c = albums.mapNotNull { a ->
                val (m, p) = a.topSong ?: return@mapNotNull null
                if (p < 5 || a.heard * 2 > a.songs) return@mapNotNull null
                Triple(a, p * (1 - a.heard.toDouble() / a.songs), "you know “${m.title}” (${p}x), ${a.songs - a.heard} of ${a.songs} songs never heard")
            }.sortedByDescending { it.second }.map { it.first to it.third }
            add("half discovered", "the album behind a favourite", c)
        }

        // 6. much loved, long not heard
        run {
            val per = albums.filter { it.plays > 0 }.map { it.perSong }.sorted()
            if (per.isEmpty()) return@run
            val bar = maxOf(1.5, per[(per.size * 0.75).toInt().coerceAtMost(per.size - 1)])
            val c = albums.filter { it.perSong >= bar && now - it.playDate > 180 * DAY }
                .sortedByDescending { it.perSong * ln((now - it.playDate).toDouble() / DAY) }
                .map { it to "${fmt1(it.perSong)} plays a song, last heard ${ago(it.playDate, now)}" }
            add("forgotten favourites", null, c)
        }

        // 7. anniversaries: first heard this week some years ago; released a round number of years ago
        run {
            val doy = nowZ.dayOfYear
            val first = albums.filter { it.loadDate != 0L && now - it.loadDate > 300 * DAY }.mapNotNull { a ->
                val z = Instant.ofEpochMilli(a.loadDate).atZone(zone)
                if (dayDistance(z.dayOfYear, doy) > 7) return@mapNotNull null
                val years = nowZ.year - z.year + (if (z.dayOfYear - doy > 180) -1 else if (doy - z.dayOfYear > 180) 1 else 0)
                if (years < 1) null else Triple(a, years * 100.0 + a.esteem, "first heard ${if (years == 1) "a year" else "$years years"} ago this week")
            }
            val released = albums.mapNotNull { a ->
                val y = a.row.years.filter { it != 0 }.distinct().singleOrNull() ?: return@mapNotNull null
                val age = nowZ.year - y
                if (age < 10 || age % 5 != 0) return@mapNotNull null
                Triple(a, age + a.esteem / 10.0, "released $y, $age years ago")
            }
            val c = (first + released).sortedByDescending { it.second }.map { it.first to it.third }
            add("anniversaries", null, c)
        }

        // 8. albums being played more and more
        run {
            val month = now - 30 * DAY
            val c = albums.mapNotNull { a ->
                val recent = a.events.count { it.date >= month && it.pct >= limit }
                if (recent < 4) return@mapNotNull null
                // plays in 30 days before that, on average since it was first heard
                val rate = if (a.loadDate >= month) 0.0 else (a.plays - recent) * 30.0 * DAY / (month - a.loadDate).coerceAtLeast(30 * DAY)
                if (recent < 2 * rate + 2) return@mapNotNull null
                Triple(a, recent / (rate + 1), "$recent plays in the last 30 days, " + if (rate < 0.05) "hardly any before" else "${fmt1(rate)} a month before")
            }.sortedByDescending { it.second }.map { it.first to it.third }
            add("on the rise", null, c)
        }

        // 9. more of the artist playing now
        if (current != null && current.artist.isNotEmpty()) {
            val c = albums.filter { it.row.artist.equals(current.artist, true) && it !== currentAlbum }
                .sortedWith(compareByDescending<AlbumStat> { it.esteem }.thenByDescending { it.perSong })
                .map { it to if (it.listens.isEmpty()) "never listened to as an album" else "as an album last ${ago(it.listens.last(), now)}" }
            add("more of ${current.artist}", null, c)
        }

        // 10. the best, not heard for a month
        run {
            val c = albums.filter { it.perSong >= 1 && it.heard >= it.songs * 0.6 && now - it.playDate > 30 * DAY }
                .sortedByDescending { it.esteem * it.perSong * it.heard / it.songs }
                .map { it to "${it.esteem}% esteem, ${fmt1(it.perSong)} plays a song, last ${ago(it.playDate, now)}" }
            add("your classics", null, c)
        }

        // 11. never played: a different handful every day
        run {
            val never = albums.filter { !it.played }
            val day = Math.floorDiv(now, DAY)
            val c = never.shuffled(Random(day)).map { it to "${it.songs} songs, ${(it.duration / 60).roundToInt()} min, never played" }
            add("never played", "${never.size} albums", c)
        }
        return out
    }

    /** the album's figures as lines, for its details */
    fun details(a: AlbumStat, now: Long): String {
        val l = ArrayList<String>()
        l.add("${a.songs} songs, ${Fmt.durationStr(a.duration)}" + if (a.genres.isNotEmpty()) "  ${bracket(a.topGenres())}" else "")
        if (!a.played) {
            l.add("never played"); return l.joinToString("\n")
        }
        l.add("heard ${a.heard} of ${a.songs} songs")
        l.add("first heard ${Fmt.rel(a.loadDate, now)}" + if (a.playDate != 0L) ", last ${Fmt.rel(a.playDate, now)}" else "")
        l.add("${a.plays} plays, a typical song ${fmt1(a.perSong)}, esteem ${a.esteem}%")
        a.topSong?.let { (m, n) -> l.add("most played: ${m.title} (${n}x)") }
        l.add(
            if (a.listens.isEmpty()) "never listened to as an album"
            else "listened to as an album ${times(a.listens.size)}, last ${Fmt.rel(a.listens.last(), now)}",
        )
        return l.joinToString("\n")
    }
}
