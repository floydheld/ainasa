package com.ainasa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class AlbumsTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val day = Albums.DAY
    private val min = 60_000L
    private val folder = Folder(1, "library", "/m/", 0)
    // a Tuesday evening in mid-December
    private val now = LocalDateTime.of(2026, 12, 15, 20, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private var nextId = 1L

    /** an album of [n] songs, songs numbered from [song0] */
    private fun album(artist: String, album: String, n: Int, song0: Long, year: Int = 2000, genres: List<String> = listOf("rock")) =
        (1..n).map { t ->
            Mp3(nextId++, song0 + t, artist, "$album $t", "", album, t, year, genres, 200.0, folder, "$artist/$album/$t.mp3")
        }

    private fun lib(files: List<Mp3>) = Lib(listOf(folder), files, emptyMap(), emptySet(), 1)

    /** plays all songs [songs] one after the other from [start], 4 minutes apart */
    private fun listen(songs: List<Long>, start: Long, pct: Int = 100) = songs.mapIndexed { i, s -> Ev(s, start + i * 4 * min, pct) }

    @Test
    fun onlyFullAlbumsWithAName() {
        val full = album("A", "Full", 10, 100)
        val loose = album("B", "Loose", 2, 200) // too few songs
        val nameless = album("C", "", 8, 300)
        val gaps = album("D", "Gaps", 5, 400).mapIndexed { i, m -> m.copy(track = 10 * (i + 1)) } // 5 of 50 tracks
        val a = Albums.build(lib(full + loose + nameless + gaps), listOf("library"), emptyList(), 84)
        assertEquals(listOf("Full"), a.map { it.row.album })
    }

    @Test
    fun figuresFromTheSongs() {
        val files = album("A", "X", 10, 100)
        val events = listen((101L..106L).toList(), now - 100 * day) + // an album listen: 6 of 10 songs
            listOf(Ev(101, now - 50 * day, 100), Ev(101, now - 40 * day, 20), Ev(102, now - 10 * day, 100))
        val a = Albums.build(lib(files), listOf("library"), events.sortedBy { it.date }, 84).single()
        assertEquals(10, a.songs)
        assertEquals(6, a.heard)
        assertEquals(8, a.plays)
        assertEquals(1.0, a.perSong, 1e-9) // plays 2, 2, 1, 1, 1, 1, 0, 0, 0, 0
        assertEquals(now - 100 * day, a.loadDate)
        assertEquals(now - 10 * day, a.playDate) // the skip 40 days ago is not a play
        assertEquals(listOf(now - 100 * day), a.listens)
        assertEquals(101L, a.topSong!!.first.songId)
        assertEquals(2000.0, a.duration, 1e-9)
    }

    @Test
    fun oneHitDoesNotMakeTheEsteem() {
        // one song played 50 times in full, three songs skipped once each
        val hit = List(50) { Ev(1, it.toLong(), 100) }
        val skipped = (2L..4L).map { listOf(Ev(it, 100, 10)) }
        // song esteems 100 and 5, 5, 5: the median, songs without events left out
        assertEquals(5, Albums.esteem(listOf(hit) + skipped + listOf(emptyList()), 84))
        assertEquals(53, Albums.esteem(listOf(hit, skipped[0]), 84)) // (100 + 5) / 2, rounded
        assertEquals(2.5, Albums.median(listOf(4.0, 1.0, 3.0, 2.0)), 1e-9)
        assertEquals(0.0, Albums.median(emptyList()), 1e-9)
        assertEquals(0, Albums.esteem(listOf(emptyList()), 84))
    }

    /** album X (songs 101-110, tracks 1-10) and the album listens found in [events] */
    private fun listensOf(events: List<Ev>): List<Long> {
        val files = album("A", "X", 10, 100) + album("B", "Other", 6, 900)
        return Albums.build(lib(files), listOf("library"), events.sortedBy { it.date }, 84).first { it.row.album == "X" }.listens
    }

    /** songs played one after the other, 4 minutes apart */
    private fun inARow(vararg songs: Long, start: Long = now - 10 * day) = songs.mapIndexed { i, s -> Ev(s, start + i * 4 * min, 100) }

    @Test
    fun albumListenInTrackOrder() {
        assertEquals(6, Albums.listenSongs(10))
        assertEquals(3, Albums.listenSongs(4))
        val start = now - 10 * day
        // all ten in order
        assertEquals(listOf(start), listensOf(inARow(101, 102, 103, 104, 105, 106, 107, 108, 109, 110)))
        // skipping and jumping ahead is fine: 7 of 10, in order
        assertEquals(listOf(start), listensOf(inARow(101, 102, 104, 105, 108, 109, 110)))
        // one other song in the middle is fine (song 901 is on the other album)
        assertEquals(listOf(start), listensOf(inARow(101, 102, 103, 901, 104, 105, 106)))
        // a song heard twice is fine
        assertEquals(listOf(start), listensOf(inARow(101, 102, 102, 103, 104, 105, 106)))
        // one song out of place among eight: 7 of 8 in order is enough
        assertEquals(listOf(start), listensOf(inARow(101, 102, 103, 105, 104, 106, 107, 108)))
    }

    @Test
    fun noAlbumListen() {
        // the album shuffled
        assertEquals(emptyList<Long>(), listensOf(inARow(105, 102, 109, 101, 107, 103, 110, 104)))
        // interleaved with other songs, as a mix plays them (songs 1001.. are on no album)
        assertEquals(emptyList<Long>(), listensOf(inARow(101, 1001, 102, 1002, 103, 1003, 104, 1004, 105, 1005, 106, 1006)))
        // two other songs in the middle end the run: 3 + 4 songs, neither reaches 6
        assertEquals(emptyList<Long>(), listensOf(inARow(101, 102, 103, 1001, 1002, 104, 105, 106, 107)))
        // in order, but hours apart
        assertEquals(emptyList<Long>(), listensOf((101L..106L).mapIndexed { i, sg -> Ev(sg, now - 10 * day + i * 2 * 3_600_000L, 100) }))
        // too little of it
        assertEquals(emptyList<Long>(), listensOf(inARow(101, 102, 103, 104, 105)))
    }

    @Test
    fun aSongOnTwoAlbums() {
        // songs 101-103 are on album X and, as tracks 1-3, on a compilation with three songs of another artist
        val x = album("A", "X", 6, 100)
        val comp = x.take(3).mapIndexed { i, m -> m.copy(id = 500L + i, album = "Best Of", filename = "c$i") } +
            album("C", "Best Of", 3, 300).map { it.copy(track = it.track + 3) }
        val a = Albums.build(lib(x + comp), listOf("library"), inARow(101, 102, 103, 104, 105, 106), 84).associateBy { it.row.album }
        assertEquals(1, a.getValue("X").listens.size)
        // the compilation had a run of its first three songs, ended by two others: half of it, no listen
        val c = a.getValue("Best Of")
        assertEquals("", c.row.artist)
        assertEquals(1, c.runs.size)
        assertEquals(0, c.listens.size)
    }

    @Test
    fun inOrder() {
        assertTrue(Albums.inOrder(listOf(1, 2, 3, 5, 9)))
        assertTrue(Albums.inOrder(listOf(1, 2, 2, 3)))
        assertTrue(!Albums.inOrder(listOf(3, 1, 2)))
        assertTrue(!Albums.inOrder(listOf(5, 2, 9, 1, 7)))
        assertTrue(Albums.inOrder(listOf(1, 2, 3, 5, 4, 6, 7, 8))) // 7 of 8
    }

    @Test
    fun rankingLikeAMix() {
        val loved = album("A", "Loved", 5, 100)
        val newOne = album("B", "New", 5, 200)
        val never = album("C", "Never", 5, 300)
        val events = (
            (0 until 10).flatMap { k -> listen((101L..105L).toList(), now - 1000 * day + k * day) } +
                listen((201L..205L).toList(), now - 5 * day)
            ).sortedBy { it.date }
        val a = Albums.build(lib(loved + newOne + never), listOf("library"), events, 84)
        fun order(s: Sorting) = Albums.rank(a, s) { 0.5 }.map { it.album.row.album }
        assertEquals("Loved", order(Sorting(sortByPlayCount = 1))[0])
        // new first: never played counts as newest (as for songs)
        assertEquals(listOf("Never", "New", "Loved"), order(Sorting(sortByLoadDate = 1)))
        // neglected: longest not played first, never played first of all
        assertEquals(listOf("Never", "Loved", "New"), order(Sorting(sortByPlayDate = -1)))
    }

    @Test
    fun genreChoice() {
        val files = album("A", "X", 6, 100, genres = listOf("rock")).mapIndexed { i, m -> if (i < 2) m.copy(genres = listOf("melancholisch")) else m }
        val a = Albums.build(lib(files), listOf("library"), emptyList(), 84).single()
        assertEquals(2.0 / 6, Albums.genreShare(a, listOf("Melancholisch")), 1e-9)
        assertTrue(Albums.genreShare(a, listOf("melancholisch")) >= Albums.GENRE_SHARE)
        assertEquals(listOf("rock", "melancholisch"), a.topGenres())
    }

    @Test
    fun proposals() {
        val evening = album("A", "Evening", 6, 100, genres = listOf("dreaming"))
        val half = album("B", "Half", 10, 200, genres = listOf("rock"))
        val started = album("C", "Started", 8, 300, genres = listOf("rock"))
        val never = album("D", "Never", 6, 400, year = 2003, genres = listOf("pop"))
        val other = album("E", "Morning", 6, 500, genres = listOf("pop"))
        val jubilee = album("F", "Jubilee", 6, 600, year = 2001, genres = listOf("pop"))
        val ev = ArrayList<Ev>()
        // "Evening": Tuesday evenings, every week for 20 weeks; "Morning" on Saturday mornings
        for (w in 1..20) {
            ev += listen((101L..106L).toList(), now - w * 7 * day)
            ev += listen((501L..506L).toList(), now - w * 7 * day + 4 * day - 10 * 3_600_000L)
        }
        // "Half": one song known by heart
        repeat(12) { ev += Ev(201, now - 300 * day + it * day, 100) }
        // "Started": three songs two days ago
        ev += listen(listOf(301L, 302L, 303L), now - 2 * day)
        ev.sortBy { it.date }
        val files = evening + half + started + never + other + jubilee
        val l = lib(files)
        val albums = Albums.build(l, listOf("library"), ev, 84)
        val p = Albums.proposals(albums, ev, l, 84, now, utc, current = null).associateBy { it.title }
        assertEquals(listOf("Started"), p.getValue("unfinished").items.map { it.first.row.album })
        assertEquals("Evening", p.getValue("for a Tuesday evening").items.first().first.row.album)
        assertEquals(listOf("Half"), p.getValue("half discovered").items.map { it.first.row.album })
        assertTrue(p.getValue("never played").items.any { it.first.row.album == "Never" })
        assertTrue(p.getValue("anniversaries").items.any { it.first.row.album == "Jubilee" && it.second == "released 2001, 25 years ago" })
        // each album once
        val all = p.values.flatMap { it.items.map { i -> i.first.key } }
        assertEquals(all.size, all.toSet().size)

        // the genres of the current song: a dreaming song brings the dreaming album
        val cur = Mp3(999, 9999, "Z", "z", "", "", 0, 0, listOf("dreaming"), 100.0, folder, "z.mp3")
        val withMood = Albums.proposals(albums, ev, l, 84, now, utc, current = cur).associateBy { it.title }
        assertEquals("Evening", withMood.getValue("genres of the current song").items.first().first.row.album)
    }
}
