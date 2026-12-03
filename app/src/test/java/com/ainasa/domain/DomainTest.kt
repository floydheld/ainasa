package com.ainasa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TitlesTest {
    @Test
    fun split() {
        assertEquals("Hurt" to "(live)", Titles.split("Hurt (live)"))
        assertEquals("Song (Part 2)" to "", Titles.split("Song (Part 2)"))
        assertEquals("A (Part 1)" to "(Remastered 2009)", Titles.split("A (Part 1) (Remastered 2009)"))
        assertEquals("X (live) (Part 2)" to "", Titles.split("X (live) (Part 2)")) // only the last group
        assertEquals("Y" to "(feat. Z)", Titles.split("  Y (feat. Z)  "))
        assertEquals("Y" to "(duplicate)", Titles.split("Y (duplicate)"))
        assertEquals("Y (x)" to "", Titles.split("Y (x)"))
        assertEquals("A" to "(Radio Edit)", Titles.split("A (Radio Edit)"))
    }

    @Test
    fun join() {
        assertEquals("Hurt (live)", Titles.join("Hurt", "(live)"))
        assertEquals("Hurt", Titles.join("Hurt", ""))
    }
}

class FormatTest {
    private val folder = Folder(1, "library", "/storage/emulated/0/sound/library/", 0xA2000000.toInt())
    private val m = Mp3(1, 1, "Gianna Nannini", "Io Senza Te", "", "Giannabest", 8, 1993, listOf("rock", "ballad"), 261.486, folder, "Gianna Nannini/x.mp3")

    @Test
    fun strings() {
        assertEquals("08.  Io Senza Te", Fmt.trackTitle(m))
        assertEquals("Io Senza Te", Fmt.trackTitle(m.copy(track = 0)))
        assertEquals("Gianna Nannini - Io Senza Te", Fmt.artistTitle(m))
        assertEquals("Gianna Nannini - 08.  Io Senza Te", Fmt.artistTrackTitle(m))
        assertEquals("Gianna Nannini - <nameless album>", Fmt.artistAlbum(m.copy(album = "")))
        assertEquals("1993  Giannabest", Fmt.yearAlbum(m))
        assertEquals("1993", Fmt.yearAlbum(m.copy(album = "")))
        assertEquals("Giannabest", Fmt.yearAlbum(m.copy(year = 0)))
        assertEquals("[ rock  ballad ]", Fmt.genreWP(m))
        assertEquals("[rock  ballad]", Fmt.genreMain(m))
        assertEquals("<no genre>", Fmt.genreWP(m.copy(genres = emptyList())))
        assertEquals("4:21", Fmt.durationStr(261.486))
        assertEquals("0:59", Fmt.durationStr(59.4))
        assertEquals("library:/Gianna Nannini/x.mp3", Fmt.fullPathShort(m))
        assertEquals("never played", Fmt.ldStr(PlayInfo.NONE, 0))
        assertEquals("", Fmt.pdStr(PlayInfo.NONE, 0))
        assertEquals("12x  87%", Fmt.pcStr(PlayInfo(1, 2, 12, 87)))
    }

    @Test
    fun rel() {
        val now = 10_000_000_000_000L
        val d = 86_400_000L
        val h = 3_600_000L
        val mi = 60_000L
        assertEquals("1y 2m ago", Fmt.rel(now - 365 * d - 60 * d - 5 * h, now))
        assertEquals("2y ago", Fmt.rel(now - 730 * d - 3 * d, now))
        assertEquals("3m 4d ago", Fmt.rel(now - 94 * d, now))
        assertEquals("2d 5h ago", Fmt.rel(now - 2 * d - 5 * h - 3 * mi, now))
        assertEquals("5h 12m ago", Fmt.rel(now - 5 * h - 12 * mi - 5000, now))
        assertEquals("7m ago", Fmt.rel(now - 7 * mi - 30_000, now))
        assertEquals("seconds ago", Fmt.rel(now - 30_000, now))
        assertEquals("in 2d", Fmt.rel(now + 2 * d + 1000, now))
        assertEquals("3 months", Fmt.rough(94 * d, false))
        assertEquals("one year", Fmt.rough(400 * d, false))
        assertEquals("12 days", Fmt.rough(12 * d, false))
        assertEquals("one hour", Fmt.rough(h + mi, false))
    }

    @Test
    fun genres() {
        assertEquals(listOf("rock", "ballad"), Fmt.normaliseGenres(listOf("rock  ballad", "Rock", " ")))
        assertEquals(listOf("a", "b", "c"), Fmt.normaliseGenres(listOf("a", "b  c")))
    }
}

class SelectorTest {
    private val m = Mp3(1, 1, "AC/DC", "Hells Bells", "(live)", "Back in Black", 1, 1980, listOf("hard rock"))

    @Test
    fun kinds() {
        assertEquals(Selector.Kind.ARTIST, Selector.artist("a").kind)
        assertEquals(Selector.Kind.ALBUM, Selector.album("a", "b").kind)
        assertEquals(Selector.Kind.TITLE, Selector.title(m).kind)
        assertEquals(Selector.Kind.SONG, Selector.song(m).kind)
        assertEquals(Selector.Kind.GENRE, Selector.genre("rock").kind)
        assertEquals(Selector.Kind.ALL, Selector.ALL.kind)
        assertEquals("AC/DC - Back in Black", Selector.album("AC/DC", "Back in Black").text)
        assertEquals("Back in Black", Selector.album("", "Back in Black").text)
        assertEquals("AC/DC (loose songs)", Selector.album("AC/DC", "").text)
        assertEquals("[rock]", Selector.genre("rock").text)
        assertEquals("AC/DC - Back in Black - Hells Bells (live)", Selector.title(m).text)
    }

    @Test
    fun matching() {
        assertTrue(Selector.artist("ac/dc").matches(m))
        assertTrue(Selector.album("", "back in black").matches(m))
        assertFalse(Selector.album("", "").matches(m))
        assertTrue(Selector.genre("HARD ROCK").matches(m))
        assertTrue(Selector.genre("").matches(m.copy(genres = emptyList())))
    }

    @Test
    fun links() {
        val s = Selector.title(m)
        val link = s.toLink()
        assertTrue(link.startsWith("http://mp3kong.enasa/?artist=AC%2FDC&album=Back+in+Black&titleUni=Hells+Bells&titleFix=%28live%29"))
        assertEquals(s, Selector.fromLink(link))
        assertEquals(s, Selector.fromLink(s.toLink("mp3kong.ainasa")))
        assertEquals(Selector.artist("Björk & Co"), Selector.fromLink("http://mp3kong.enasa/?artist=Bj%C3%B6rk+%26+Co"))
        assertNull(Selector.fromLink("http://example.com/?artist=x"))
    }
}

class EsteemTest {
    @Test
    fun formula() {
        assertEquals(0, Esteem.compute(emptyList(), 84))
        assertEquals(100, Esteem.compute(listOf(100, 100), 84))
        // avg 60, 1 of 2 over 84 -> (60 + 50) / 2 = 55
        assertEquals(55, Esteem.compute(listOf(100, 20), 84))
        // limit changes the result
        assertEquals(30, Esteem.compute(listOf(60), 84))
        assertEquals(80, Esteem.compute(listOf(60), 50))
    }
}

class InSyncTest {
    private val a = Mp3(artist = "ABBA", titleUni = "SOS", titleFix = "", album = "x", track = 1, year = 1975, genres = listOf("pop", "Disco"))

    @Test
    fun compare() {
        assertTrue(InSync.inSync(a, a.copy(artist = "abba", genres = listOf("disco", "POP"), duration = 3.0)))
        assertEquals(listOf("genre", "track", "year"), InSync.diff(a, a.copy(genres = listOf("pop"), track = 2, year = 1976)))
        assertEquals(listOf("artist", "titleUni", "titleFix", "album"), InSync.diff(a, a.copy(artist = "b", titleUni = "c", titleFix = "(live)", album = "d")))
    }
}

class QueriesTest {
    private val lib: Lib
    private val f1 = Folder(1, "library", "/l/", 0xFF000000.toInt())
    private val f2 = Folder(2, "inbox", "/i/", 0xFF006400.toInt())

    init {
        val files = ArrayList<Mp3>()
        var id = 1L
        // full album: 10 files, tracks 1..10
        for (t in 1..10) files.add(Mp3(id++, id, "Air", "t$t", "", "Moon Safari", t, 1998, listOf("ambient"), 200.0, f1, "air/$t.mp3"))
        // incomplete: 3 files of an album with track numbers up to 12
        for (t in listOf(2, 7, 12)) files.add(Mp3(id++, id, "Beck", "b$t", "", "Odelay", t, 1996, listOf("rock"), 200.0, f1, "beck/$t.mp3"))
        // compilation: 3 artists with 1 file each in "Bravo Hits"
        for (a in listOf("X", "Y", "Z")) files.add(Mp3(id++, id, a, "hit", "", "Bravo Hits", 1, 2000, emptyList(), 200.0, f2, "bravo/$a.mp3"))
        // same album name, two artists with >= 4 files each: stay separate
        for (a in listOf("P", "Q")) for (t in 1..4) files.add(Mp3(id++, id, a, "g$t", "", "Greatest Hits", t, 1990, emptyList(), 200.0, f1, "gh/$a$t.mp3"))
        lib = Lib(listOf(f1, f2), files, emptyMap(), emptySet(), 1)
    }

    private val all = listOf("library", "inbox")

    @Test
    fun neverCaseSensitive() {
        assertEquals(lib.files.size, lib.filesIn(listOf("LIBRARY", "Inbox")).size)
        assertEquals(3, lib.filesIn(listOf("INBOX")).size)
        assertEquals("library", lib.folder("Library")?.name)
        assertTrue(Selector.artist("air").sameAs(Selector.artist("AIR")))
        assertFalse(Selector.artist("air").sameAs(Selector.album("air", "")))
        assertEquals("Air", Selector.fromLink("http://MP3KONG.enasa/?ARTIST=Air")?.artist)
        assertEquals(1, Queries.titles(lib, all, true, true, Selector(artist = "AIR", album = "moon safari", titleUni = "T1", titleFix = "")).size)
    }

    @Test
    fun fullAlbum() {
        assertTrue(Queries.isFullAlbum(10, 10))
        assertFalse(Queries.isFullAlbum(4, 4))
        assertFalse(Queries.isFullAlbum(5, 12))
        assertTrue(Queries.isFullAlbum(5, 9))
    }

    @Test
    fun albums() {
        val rows = Queries.albums(lib, all, Queries.AlbumMode.ALL)
        val bravo = rows.single { it.album == "Bravo Hits" }
        assertEquals("", bravo.artist)
        assertEquals(3, bravo.fileCount)
        assertEquals(2, rows.count { it.album == "Greatest Hits" })
        assertEquals(listOf("Moon Safari"), Queries.albums(lib, all, Queries.AlbumMode.FULL).map { it.album })
        assertEquals(listOf("Bravo Hits"), Queries.albums(lib, all, Queries.AlbumMode.COMPILATIONS).map { it.album })
        assertTrue(Queries.isAlbumCompilation(lib, "bravo hits"))
        assertFalse(Queries.isAlbumCompilation(lib, "Moon Safari"))
    }

    @Test
    fun artists() {
        assertEquals(listOf("Air"), Queries.artists(lib, all, Queries.Mode.FULL).map { it.artist })
        assertFalse("Air" in Queries.artists(lib, all, Queries.Mode.LOOSE).map { it.artist })
        assertEquals(listOf("Beck"), Queries.artists(lib, all, Queries.Mode.ALL, listOf("ec")).map { it.artist })
        assertEquals(listOf("X", "Y", "Z"), Queries.artists(lib, listOf("inbox"), Queries.Mode.ALL).map { it.artist })
    }

    @Test
    fun genresAndSearch() {
        val g = Queries.genres(lib, all)
        assertEquals("", g.first().genre)
        assertEquals(11, g.first().fileCount)
        assertEquals(listOf("rock"), Queries.genres(lib, all, listOf("ro")).map { it.genre })
        assertEquals(3, Queries.titlesSearch(lib, all, listOf("beck")).size)
        assertEquals(3, Queries.titlesSearch(lib, all, listOf("beck", "odelay", "b")).size)
    }

    @Test
    fun ordering() {
        val l = Lib(listOf(f1), listOf(
            Mp3(1, 1, "Zappa", "a", folder = f1), Mp3(2, 2, "Ärzte", "b", folder = f1), Mp3(3, 3, "abba", "c", folder = f1),
        ), emptyMap(), emptySet(), 1)
        val order = Queries.titles(l, listOf("library"), true, true, null).map { it.artist }
        assertEquals(listOf("abba", "Ärzte", "Zappa"), order)
    }
}

class MixTest {
    private val f = Folder(1, "library", "/l/", 0)
    private val day = 86_400_000L

    private fun m(id: Long, pi: PlayInfo, artist: String = "a$id") = Mp3(id, id, artist, "t$id", folder = f, filename = "$id.mp3", genres = listOf("rock"), playInfo = pi)

    @Test
    fun filterSortLimit() {
        val files = (1..100L).map { m(it, PlayInfo(it * day, it * day, it.toInt(), it.toInt())) } +
            m(1000, PlayInfo.NONE)
        val lib = Lib(listOf(f), files, emptyMap(), emptySet(), 1)
        val mix = MixDef(null).addSources(listOf("library"), listOf(Selector.genre("rock"))).copy(sorting = Sorting(sortByEsteem = 1))
        val r = MixEngine { 0.5 }.evaluate(lib, mix)
        assertEquals(84, r.files.size)
        assertEquals(1000L, r.files.first().id) // esteem 0 counts as top with +1
        assertEquals(100L, r.files[1].id)
        // raising the play count minimum excludes never-played files
        val r2 = MixEngine { 0.5 }.evaluate(lib, mix.copy(filterFactors = FilterFactors(minPlayCount = 0.5)))
        assertFalse(r2.files.any { it.id == 1000L })
        assertTrue(r2.files.all { it.playInfo.playCount >= 50 })
    }

    @Test
    fun noDuplicatesFromTwoSources() {
        val files = (1..5L).map { m(it, PlayInfo.NONE, "same") }
        val lib = Lib(listOf(f), files, emptyMap(), emptySet(), 1)
        val mix = MixDef(null).addSources(listOf("library"), listOf(Selector.artist("same"), Selector.genre("rock")))
        assertEquals(5, MixEngine().evaluate(lib, mix).files.size)
    }

    @Test
    fun neverPlayedPassDateFilters() {
        val files = listOf(m(1, PlayInfo.NONE), m(2, PlayInfo(10 * day, 20 * day, 3, 50)), m(3, PlayInfo(30 * day, 40 * day, 3, 50)))
        val lib = Lib(listOf(f), files, emptyMap(), emptySet(), 1)
        val mix = MixDef(null).addSources(listOf("library"), listOf(Selector.ALL)).copy(filterFactors = FilterFactors(minLoadDate = 0.6))
        val ids = MixEngine().evaluate(lib, mix).files.map { it.id }.toSet()
        assertEquals(setOf(1L, 3L), ids)
    }

    @Test
    fun json() {
        val js = """{ "name": "x", "foldersMp3KongsList": [ { "foldernames": ["library"], "mp3Kongs": [ {"artist":null,"album":null,"titleUni":null,"titleFix":null,"genre":"rock"} ] } ],
          "filterFactors": {"minLoadDate":0.0,"maxLoadDate":1.0,"minPlayDate":0.0,"maxPlayDate":1.0,"minPlayCount":0.0,"maxPlayCount":1.0,"minEsteem":0.0,"maxEsteem":1.0},
          "sorting": {"sortByLoadDate":1,"sortByPlayDate":-1,"sortByPlayCount":0,"sortByEsteem":0,"sortRandomly":0.4} }"""
        val mix = MixDef.fromJson(js)
        assertEquals("x", mix.name)
        assertEquals(Selector.genre("rock"), mix.foldersMp3KongsList[0].mp3Kongs[0])
        assertEquals(0.4, mix.sorting.sortRandomly, 0.0)
        assertEquals(mix, MixDef.fromJson(mix.toJson()))
        assertEquals(listOf(mix), MixDef.listFromJson("[$js]"))
    }
}

class RestructureTest {
    private val m = Mp3(artist = "AC/DC", titleUni = "Hells Bells", titleFix = "(live)", album = "Back: in Black?", track = 1, year = 1980)

    @Test
    fun clean() {
        assertEquals("AC DC", Restructure.clean("AC/DC"))
        assertEquals("a b c d e f g h i", Restructure.clean("a/b:c*d?e\"f\\g<h>i|").trim())
    }

    @Test
    fun cases() {
        assertEquals("AC DC/1980 - Back  in Black/01 - Hells Bells (live).mp3", Restructure.target(m, ".MP3", 4, 10, 10))
        assertEquals("AC DC/Hells Bells (live).mp3", Restructure.target(m.copy(album = ""), "mp3", 4, 10, 10))
        assertEquals("AC DC/Back  in Black - 01 - Hells Bells (live).mp3", Restructure.target(m, "mp3", 3, 4, 10))
        assertEquals("AC DC/Hells Bells (live).flac", Restructure.target(m.copy(album = "", track = 0), "flac", 0, 4, 0))
        assertEquals("various artists/Back  in Black/AC DC - 01 - Hells Bells (live).mp3", Restructure.target(m, "mp3", 1, 1, 4))
        assertEquals("various artists/loose tracks/AC DC - Hells Bells (live).mp3", Restructure.target(m.copy(album = ""), "mp3", 1, 1, 4))
        assertEquals("various artists/loose tracks/AC DC - Back  in Black - 01 - Hells Bells (live).mp3", Restructure.target(m, "mp3", 1, 1, 1))
        assertEquals("various artists/loose tracks/AC DC - Hells Bells (live).mp3", Restructure.target(m.copy(album = ""), "mp3", 1, 1, 1))
        assertEquals("1980 - X/Y.mp3", Restructure.target(Mp3(artist = "", titleUni = "Y", album = "X", year = 1980), "mp3", 4, 0, 0).removePrefix("/"))
    }
}

class TicksTest {
    @Test
    fun convert() {
        val utc = ZoneId.of("UTC")
        assertEquals(0L, Ticks.toEpochMs(Ticks.TICKS_AT_EPOCH, utc))
        // 633355806600000000 = 2008-01-10 16:51:00 local
        val vienna = ZoneId.of("Europe/Vienna")
        val ms = Ticks.toEpochMs(633355806600000000L, vienna)
        assertEquals(LocalDateTime.of(2008, 1, 10, 16, 51), LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), vienna))
        // DST overlap: earlier instant
        val overlap = LocalDateTime.of(2020, 10, 25, 2, 30)
        val ticks = Ticks.TICKS_AT_EPOCH + overlap.toEpochSecond(java.time.ZoneOffset.UTC) * 10_000_000L
        assertEquals(overlap.atZone(vienna).withEarlierOffsetAtOverlap().toInstant().toEpochMilli(), Ticks.toEpochMs(ticks, vienna))
    }
}

class LibTxtTest {
    private val zone = ZoneId.of("Europe/Vienna")

    @Test
    fun short2026() {
        val lines = """
            enasa database backup on 06/04/2020 09:52:24
            song entries: 2
            playevent entries: 3

            song:;Air;La Femme d'Argent
            playevent:;2008-01-02 10:00:00;100
            playevent:;2009-03-04 11:00:00;45
            song:;Beck;Loser
            playevent:;2010-05-06 12:30:00;98
        """.trimIndent().lines()
        val p = LibTxt.parse(lines, zone)
        assertEquals(2, p.songCount)
        assertEquals(3, p.eventCount)
        assertEquals(2, p.songs.size)
        assertEquals(2, p.songs[0].events.size)
        assertFalse(p.hasFiles)
        assertEquals(LocalDateTime.of(2008, 1, 2, 10, 0).atZone(zone).toInstant().toEpochMilli(), p.songs[0].events[0].first)
    }

    @Test
    fun full2019() {
        val lines = """
            enasa database backup on 24/11/2019 20:43:00
            folder entries: 1
            song entries: 1
            file entries: 1
            playevent entries: 1

            folder:;library;/storage/emulated/0/sound/library/;-1577058304
            song:;Gianna Nannini;Io Senza Te
            file:;Giannabest;08;;1993;rock  ballad;261,486;library;Gianna Nannini/x.mp3
            playevent:;02/01/2008 10:00:00;100
        """.trimIndent().lines()
        val p = LibTxt.parse(lines, zone)
        assertEquals(1, p.folders.size)
        assertEquals(0xA2000000.toInt(), p.folders[0].color)
        val f = p.songs[0].files[0]
        assertEquals(8, f.track)
        assertEquals(1993, f.year)
        assertEquals(listOf("rock", "ballad"), f.genres)
        assertEquals(261.486, f.duration, 1e-9)
        assertEquals(LocalDateTime.of(2008, 1, 2, 10, 0).atZone(zone).toInstant().toEpochMilli(), p.songs[0].events[0].first)
    }

    @Test
    fun roundTrip() {
        val folder = Folder(1, "library", "/l/", 0xA2000000.toInt())
        val m = Mp3(1, 1, "A", "B", "(live)", "C", 3, 0, listOf("x", "y"), 12.5, folder, "a/b.mp3")
        val date = LocalDateTime.of(2020, 1, 1, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val lines = LibTxt.header(0, 1, 1, 1, 1, zone) + LibTxt.folderLine(folder) + LibTxt.songLine("A", "B") + LibTxt.fileLine(m) + LibTxt.eventLine(date, 77, zone)
        val p = LibTxt.parse(lines, zone)
        val f = p.songs[0].files[0]
        assertEquals(LibTxt.FileLine("C", 3, "(live)", 0, listOf("x", "y"), 12.5, "library", "a/b.mp3"), f)
        assertEquals(date to 77, p.songs[0].events[0])
    }

    @Test(expected = LibTxt.ParseError::class)
    fun badLine() {
        LibTxt.parse(listOf("enasa database backup on x", "song:;a;b", "garbage"), zone)
    }

    @Test
    fun bluetooth() {
        val js = """[{"name":"Speaker","address":"00:11:22:33:44:55","autoconnectOnPlay":false,"autoPlayOnConnect":true,"addressToConnectAfterDisconnect":null,"useForEspHomeConnection":true}]"""
        val l = BtDevice.listFromJson(js)
        assertEquals("none", l[0].icon)
        assertTrue(l[0].autoPlayOnConnect)
        assertEquals(l, BtDevice.listFromJson(BtDevice.listToJson(l)))
    }

    @Test
    fun sleepStats() {
        val lines = listOf("Am 09.11.2006: von 02:21   bis 07:30,    also 0,215887523147103, 05:10", "10.11.2006        05:12        10:30        05:17", "11.11.2006\t23:45\t07:06\t07:21")
        val n = SleepStats.parse(lines, zone)
        assertEquals(2, n.size)
        assertEquals("10.11.2006\t05:12\t10:30\t05:18".substring(0, 22), SleepStats.line(n[0], zone).substring(0, 22))
        assertEquals("11.11.2006\t23:45\t07:06\t07:21", SleepStats.line(n[1], zone))
    }
}
