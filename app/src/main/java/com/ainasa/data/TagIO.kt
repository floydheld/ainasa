package com.ainasa.data

import com.ainasa.domain.Fmt
import com.ainasa.domain.Mp3
import com.ainasa.domain.Titles
import org.jaudiotagger.audio.AudioFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.id3.ID3v22Tag
import org.jaudiotagger.tag.id3.ID3v23Tag
import org.jaudiotagger.tag.id3.ID3v24Frame
import org.jaudiotagger.tag.id3.ID3v24Tag
import org.jaudiotagger.tag.id3.ID3v23Frame
import org.jaudiotagger.tag.id3.framebody.AbstractFrameBodyTextInfo
import org.jaudiotagger.tag.id3.framebody.FrameBodyTCON
import org.jaudiotagger.tag.reference.GenreTypes
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/** SPEC §4: tag reading and writing for mp3, FLAC, OGG Vorbis, Opus, M4A */
object TagIO {
    val EXTENSIONS = setOf("mp3", "flac", "ogg", "opus", "m4a")

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
        try {
            TagOptionSingleton.getInstance().isAndroid = System.getProperty("java.vendor")?.contains("Android", true) == true
        } catch (_: Throwable) {
        }
    }

    fun isAudio(name: String) = name.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** the six editable fields + duration */
    data class Fields(
        val artist: String, val title: String, val album: String, val track: Int, val year: Int,
        val genres: List<String>, val duration: Double,
    )

    class TagException(msg: String, cause: Throwable? = null) : Exception(msg, cause)

    fun read(file: File): Fields {
        if (!file.exists()) throw TagException("doesn't exist")
        return try {
            if (file.name.endsWith(".opus", true)) readOpus(file) else readJat(file)
        } catch (e: TagException) {
            throw e
        } catch (e: Throwable) {
            throw TagException(e.javaClass.simpleName + ": " + (e.message ?: ""), e)
        }
    }

    /** reads the tag into a copy of [m] (location and statistics kept) */
    fun readInto(m: Mp3): Mp3 {
        val f = read(File(m.fullPath))
        val (u, x) = Titles.split(f.title)
        return m.copy(
            artist = f.artist.trim(), titleUni = u, titleFix = x, album = f.album.trim(), track = f.track, year = f.year,
            genres = f.genres, duration = if (f.duration > 0) f.duration else m.duration,
        )
    }

    fun write(m: Mp3) {
        val file = File(m.fullPath)
        if (!file.exists()) throw TagException("doesn't exist")
        try {
            if (file.name.endsWith(".opus", true)) writeOpus(file, m) else writeJat(file, m)
        } catch (e: Throwable) {
            throw TagException(e.javaClass.simpleName + ": " + (e.message ?: ""), e)
        }
        // verify: what was written must read back in sync (SPEC §4.2)
        val back = try { readInto(m) } catch (e: Exception) { throw TagException("the written tag cannot be read back: ${e.message}", e) }
        val diff = com.ainasa.domain.InSync.diff(m, back)
        if (diff.isNotEmpty()) throw TagException("the written tag reads back differently (${diff.joinToString(", ")})")
    }

    // ------------------------------------------------------------------ parsing helpers

    fun number(s: String?): Int {
        if (s == null) return 0
        val d = s.trim().takeWhile { it.isDigit() }
        return d.toIntOrNull() ?: 0
    }

    fun year(s: String?): Int {
        if (s == null) return 0
        val m = Regex("""\d{4}""").find(s) ?: return number(s)
        return m.value.toInt()
    }

    private fun v1Genre(n: String): String? {
        val i = n.toIntOrNull() ?: return null
        return when (n.uppercase()) {
            else -> try { GenreTypes.getInstanceOf().getValueForId(i) } catch (_: Exception) { null }
        }
    }

    private fun ref(n: String): String = when (n.uppercase()) {
        "RX" -> "Remix"
        "CR" -> "Cover"
        else -> v1Genre(n) ?: n
    }

    /**
     * ID3v2 TCON as TagLib# reads it: v2.4 values separated by NUL, numeric values are ID3v1 genres;
     * v2.2/2.3: leading "(nn)" references, the rest split at '/'.
     */
    fun parseTcon(values: List<String>, v24: Boolean): List<String> {
        val out = ArrayList<String>()
        for (raw in values) {
            var value = raw.trim()
            if (value.isEmpty()) continue
            if (v24) {
                out.add(if (value.all { it.isDigit() }) v1Genre(value) ?: value else value)
                continue
            }
            while (value.length > 1 && value[0] == '(') {
                if (value.startsWith("((")) {
                    value = value.substring(1); break
                }
                val closing = value.indexOf(')')
                if (closing < 0) break
                val number = value.substring(1, closing)
                val text = ref(number)
                out.add(text)
                value = value.substring(closing + 1).trimStart('/', ' ')
                if (value.startsWith(text)) value = value.substring(text.length).trimStart('/', ' ')
            }
            if (value.isNotEmpty()) {
                for (p in value.split('/')) {
                    val t = p.trim()
                    if (t.isNotEmpty()) out.add(if (t.all { it.isDigit() }) v1Genre(t) ?: t else t)
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ jaudiotagger formats

    private fun readJat(file: File): Fields {
        val af: AudioFile = AudioFileIO.read(file)
        val duration = try { af.audioHeader.preciseTrackLength } catch (_: Throwable) { af.audioHeader.trackLength.toDouble() }
        var tag: Tag? = af.tag
        var genres: List<String>
        if (af is MP3File && af.hasID3v2Tag()) {
            val id3 = af.iD3v2Tag
            tag = id3
            genres = parseTcon(tconValues(id3), id3 is ID3v24Tag)
        } else {
            genres = tag?.let { t -> try { t.getAll(FieldKey.GENRE) } catch (_: Exception) { emptyList() } } ?: emptyList()
            if (af is MP3File) genres = parseTcon(genres, false)
        }
        val t = tag
        fun first(k: FieldKey) = try { t?.getFirst(k) ?: "" } catch (_: Exception) { "" }
        return Fields(
            first(FieldKey.ARTIST), first(FieldKey.TITLE), first(FieldKey.ALBUM), number(first(FieldKey.TRACK)),
            year(first(FieldKey.YEAR)), Fmt.normaliseGenres(genres), duration,
        )
    }

    private fun tconValues(id3: AbstractID3v2Tag): List<String> {
        val id = if (id3 is ID3v22Tag) "TCO" else "TCON"
        val f = id3.getFrame(id) ?: return emptyList()
        val frames: List<Any?> = if (f is List<*>) f else listOf(f)
        val out = ArrayList<String>()
        for (x in frames) {
            val body = (x as? AbstractID3v2Frame)?.body as? AbstractFrameBodyTextInfo ?: continue
            out.addAll(body.values)
        }
        return out
    }

    private fun writeJat(file: File, m: Mp3) {
        val af = AudioFileIO.read(file)
        if (af is MP3File) {
            var id3 = af.iD3v2Tag
            if (id3 == null) {
                id3 = ID3v23Tag()
                af.iD3v2Tag = id3
            }
            setCommon(id3, m)
            id3.deleteField(FieldKey.GENRE)
            if (m.genres.isNotEmpty()) {
                val v24 = id3 is ID3v24Tag
                val body = FrameBodyTCON()
                body.text = if (v24) m.genres.joinToString("\u0000") else m.genres.joinToString("/")
                val frame = when (id3) {
                    is ID3v24Tag -> ID3v24Frame("TCON")
                    is ID3v23Tag -> ID3v23Frame("TCON")
                    else -> null
                }
                if (frame != null) {
                    frame.body = body
                    id3.setFrame(frame)
                } else id3.setField(FieldKey.GENRE, m.genres.joinToString("/"))
            }
            af.iD3v1Tag?.let { v1 ->
                try {
                    setCommon(v1, m)
                } catch (_: Exception) {
                }
            }
        } else {
            val tag = af.tag ?: af.createDefaultTag()
            setCommon(tag, m)
            tag.deleteField(FieldKey.GENRE)
            for (g in m.genres) tag.addField(FieldKey.GENRE, g)
            af.tag = tag
        }
        af.commit()
    }

    private fun setCommon(tag: Tag, m: Mp3) {
        fun put(k: FieldKey, v: String) {
            if (v.isEmpty()) {
                try { tag.deleteField(k) } catch (_: Exception) {}
            } else tag.setField(k, v)
        }
        put(FieldKey.ARTIST, m.artist)
        put(FieldKey.TITLE, m.title)
        put(FieldKey.ALBUM, m.album)
        put(FieldKey.TRACK, if (m.track == 0) "" else m.track.toString())
        put(FieldKey.YEAR, if (m.year == 0) "" else m.year.toString())
    }

    // ------------------------------------------------------------------ opus

    private fun readOpus(file: File): Fields {
        val t = OggOpus.read(file)
        fun all(k: String) = t.comments.filter { it.first.equals(k, true) }.map { it.second }
        fun first(k: String) = all(k).firstOrNull() ?: ""
        return Fields(
            first("ARTIST"), first("TITLE"), first("ALBUM"), number(first("TRACKNUMBER")), year(first("DATE")),
            Fmt.normaliseGenres(all("GENRE")), t.duration,
        )
    }

    private val OPUS_KEYS = setOf("ARTIST", "TITLE", "ALBUM", "TRACKNUMBER", "DATE", "GENRE")

    private fun writeOpus(file: File, m: Mp3) {
        val t = OggOpus.read(file)
        val kept = t.comments.filter { it.first.uppercase() !in OPUS_KEYS }.toMutableList()
        fun add(k: String, v: String) { if (v.isNotEmpty()) kept.add(k to v) }
        add("ARTIST", m.artist)
        add("TITLE", m.title)
        add("ALBUM", m.album)
        if (m.track != 0) add("TRACKNUMBER", m.track.toString())
        if (m.year != 0) add("DATE", m.year.toString())
        for (g in m.genres) add("GENRE", g)
        OggOpus.write(file, kept)
    }

    fun mimeType(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/ogg"
        "m4a" -> "audio/mp4"
        else -> "audio/*"
    }
}
