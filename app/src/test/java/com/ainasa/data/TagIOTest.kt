package com.ainasa.data

import com.ainasa.domain.Folder
import com.ainasa.domain.InSync
import com.ainasa.domain.Mp3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** SPEC §4 / §20 point 2: tag round trip for each format (test files from mutagen's test data) */
class TagIOTest {
    private fun copy(name: String): File {
        val src = File(javaClass.getResource("/audio/$name")!!.toURI())
        val dir = Files.createTempDirectory("ainasa").toFile()
        val f = File(dir, name)
        src.copyTo(f)
        return f
    }

    private fun mp3For(f: File, genres: List<String>) = Mp3(
        id = 1, artist = "Björk", titleUni = "Jóga", titleFix = "(live)", album = "Homogenic; Live", track = 7, year = 1997,
        genres = genres, folder = Folder(1, "t", f.parentFile.path + "/", 0), filename = f.name,
    )

    private fun roundTrip(name: String) {
        val f = copy(name)
        TagIO.read(f) // readable before
        val m = mp3For(f, listOf("trip-hop", "electronic", "geil, hit me"))
        TagIO.write(m)
        val back = TagIO.readInto(m.copy(artist = "", titleUni = "", titleFix = "", album = "", track = 0, year = 0, genres = emptyList()))
        assertTrue("$name: ${InSync.diff(m, back)} $back", InSync.inSync(m, back))
        assertEquals(m.genres, back.genres)
        // write again with fewer genres: old values must disappear
        val m2 = m.copy(genres = listOf("pop"), track = 0, year = 0, album = "")
        TagIO.write(m2)
        val back2 = TagIO.readInto(m2)
        assertTrue("$name second: ${InSync.diff(m2, back2)}", InSync.inSync(m2, back2))
        assertTrue("$name duration", TagIO.read(f).duration >= 0)
    }

    @Test fun mp3() = roundTrip("silence-44-s.mp3")
    @Test fun mp3NoTags() = roundTrip("no-tags.mp3")
    @Test fun mp3v22() = roundTrip("id3v22-test.mp3")
    @Test fun mp3Enasa() = roundTrip("enasa-test1.mp3")
    @Test fun flac() = roundTrip("silence-44-s.flac")
    @Test fun flacNoTags() = roundTrip("no-tags.flac")
    @Test fun ogg() = roundTrip("empty.ogg")
    @Test fun oggMultipage() = roundTrip("multipagecomment.ogg")
    @Test fun opus() = roundTrip("example.opus")
    @Test fun m4a() = roundTrip("has-tags.m4a")
    /** jaudiotagger cannot add metadata to an m4a that has no udta box at all: the write must fail loudly */
    @Test(expected = TagIO.TagException::class)
    fun m4aNoTags() = roundTrip("no-tags.m4a")

    @Test
    fun opusLargeCommentKeepsAudio() {
        val f = copy("example.opus")
        val before = OggOpus.read(f)
        val big = "x".repeat(100_000)
        OggOpus.write(f, before.comments + ("COMMENT" to big))
        val after = OggOpus.read(f)
        assertEquals(before.duration, after.duration, 1e-9)
        assertEquals(big, after.comments.last { it.first == "COMMENT" }.second)
        OggOpus.write(f, before.comments)
        val again = OggOpus.read(f)
        assertEquals(before.comments, again.comments)
        assertEquals(before.duration, again.duration, 1e-9)
        assertTrue(before.duration > 0)
    }

    @Test
    fun tconAsTagLibSharp() {
        assertEquals(listOf("Rock", "Ballad", "Other"), TagIO.parseTcon(listOf("(17)Ballad/Other"), false))
        assertEquals(listOf("Rock", "Pop"), TagIO.parseTcon(listOf("(17)(13)"), false))
        assertEquals(listOf("Rock"), TagIO.parseTcon(listOf("(17)Rock"), false))
        assertEquals(listOf("rock", "ballad"), TagIO.parseTcon(listOf("rock/ballad"), false))
        assertEquals(listOf("(foo)"), TagIO.parseTcon(listOf("((foo)"), false))
        assertEquals(listOf("Remix", "Cover"), TagIO.parseTcon(listOf("(RX)(CR)"), false))
        assertEquals(listOf("Rock", "rock  ballad"), TagIO.parseTcon(listOf("17", "rock  ballad"), true))
        assertEquals(listOf("a/b"), TagIO.parseTcon(listOf("a/b"), true))
    }
}
