package com.ainasa.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** SPEC §15.2 library text export/import */
object LibTxt {
    data class FolderLine(val name: String, val path: String, val color: Int)
    data class FileLine(
        val album: String, val track: Int, val titleFix: String, val year: Int, val genres: List<String>,
        val duration: Double, val foldername: String, val filename: String,
    )
    data class SongBlock(val artist: String, val titleUni: String, val files: MutableList<FileLine> = ArrayList(), val events: MutableList<Pair<Long, Int>> = ArrayList())
    data class Parsed(
        val exportedOn: String?, val folderCount: Int?, val songCount: Int?, val fileCount: Int?, val eventCount: Int?,
        val folders: List<FolderLine>, val songs: List<SongBlock>,
    ) {
        val hasFiles get() = songs.any { it.files.isNotEmpty() }
    }

    class ParseError(val lineNumber: Int, val line: String) : Exception("line $lineNumber is not parseable:\n$line")

    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val gbFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")

    fun parseDate(s: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        for (f in listOf(isoFmt, gbFmt)) {
            try {
                return LocalDateTime.parse(s.trim(), f).atZone(zone).toInstant().toEpochMilli()
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun parse(lines: List<String>, zone: ZoneId = ZoneId.systemDefault()): Parsed {
        var exportedOn: String? = null
        var folderCount: Int? = null
        var songCount: Int? = null
        var fileCount: Int? = null
        var eventCount: Int? = null
        val folders = ArrayList<FolderLine>()
        val songs = ArrayList<SongBlock>()
        var song: SongBlock? = null
        for ((idx, raw) in lines.withIndex()) {
            val line = raw.trimEnd('\r')
            val n = idx + 1
            fun fail(): Nothing = throw ParseError(n, line)
            fun count(prefix: String) = line.substring(prefix.length).trim().toIntOrNull() ?: fail()
            when {
                line.isBlank() -> {}
                line.startsWith("enasa database backup on ", true) -> exportedOn = line.substring("enasa database backup on ".length)
                line.startsWith("folder entries: ", true) -> folderCount = count("folder entries: ")
                line.startsWith("song entries: ", true) -> songCount = count("song entries: ")
                line.startsWith("file entries: ", true) -> fileCount = count("file entries: ")
                line.startsWith("playevent entries: ", true) -> eventCount = count("playevent entries: ")
                line.startsWith("folder:;", true) -> {
                    val c = line.split(';')
                    if (c.size != 4) fail()
                    folders.add(FolderLine(c[1], c[2], c[3].trim().toLongOrNull()?.toInt() ?: fail()))
                }
                line.startsWith("song:;", true) -> {
                    val c = line.split(';')
                    if (c.size != 3) fail()
                    song = SongBlock(c[1], c[2]).also { songs.add(it) }
                }
                line.startsWith("file:;", true) -> {
                    val c = line.split(';')
                    if (c.size != 9) fail()
                    val s = song ?: fail()
                    s.files.add(
                        FileLine(
                            c[1], c[2].trim().ifEmpty { "0" }.toIntOrNull() ?: fail(), c[3],
                            c[4].trim().ifEmpty { "0" }.toIntOrNull() ?: fail(), Fmt.splitGenres(c[5]),
                            c[6].trim().replace(',', '.').toDoubleOrNull() ?: fail(), c[7], c[8],
                        ),
                    )
                }
                line.startsWith("playevent:;", true) -> {
                    val c = line.split(';')
                    if (c.size != 3) fail()
                    val s = song ?: fail()
                    val d = parseDate(c[1], zone) ?: fail()
                    val p = c[2].trim().toIntOrNull() ?: fail()
                    s.events.add(d to p.coerceIn(1, 100))
                }
                else -> fail()
            }
        }
        return Parsed(exportedOn, folderCount, songCount, fileCount, eventCount, folders, songs)
    }

    private val headerFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")

    /** one field: ';' and line breaks would break the format */
    fun safe(s: String, warn: (String) -> Unit = {}): String {
        if (s.none { it == ';' || it == '\n' || it == '\r' }) return s
        warn("export: replaced characters in '$s'")
        return s.replace(';', ',').replace('\n', ' ').replace('\r', ' ')
    }

    fun header(now: Long, folders: Int, songs: Int, files: Int, events: Int, zone: ZoneId = ZoneId.systemDefault()) = listOf(
        "enasa database backup on " + headerFmt.format(Instant.ofEpochMilli(now).atZone(zone)),
        "folder entries: $folders",
        "song entries: $songs",
        "file entries: $files",
        "playevent entries: $events",
        "",
    )

    fun folderLine(f: Folder) = "folder:;${f.name};${f.path};${f.color}"
    fun songLine(artist: String, titleUni: String, warn: (String) -> Unit = {}) = "song:;${safe(artist, warn)};${safe(titleUni, warn)}"
    fun fileLine(m: Mp3, warn: (String) -> Unit = {}) = "file:;" + listOf(
        safe(m.album, warn), if (m.track == 0) "" else "%02d".format(m.track), safe(m.titleFix, warn),
        if (m.year == 0) "" else m.year.toString(), safe(Fmt.genresJoined(m.genres), warn), m.duration.toString(),
        m.folder?.name ?: "", safe(m.filename, warn),
    ).joinToString(";")

    fun eventLine(date: Long, pct: Int, zone: ZoneId = ZoneId.systemDefault()) =
        "playevent:;" + isoFmt.format(Instant.ofEpochMilli(date).atZone(zone)) + ";" + pct
}

/** SPEC §12.1, §15.4 */
@Serializable
data class BtDevice(
    val name: String,
    val address: String,
    val autoconnectOnPlay: Boolean = false,
    val autoPlayOnConnect: Boolean = false,
    val addressToConnectAfterDisconnect: String? = null,
    val useForEspHomeConnection: Boolean = false,
    val icon: String = "none",
) {
    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        fun fromJson(s: String): BtDevice = json.decodeFromString(serializer(), s)
        fun listFromJson(s: String): List<BtDevice> = json.decodeFromString(ListSerializer(serializer()), s)
        fun listToJson(l: List<BtDevice>): String = json.encodeToString(ListSerializer(serializer()), l)
        val ICONS = listOf("none", "speaker", "headphones")
    }

    fun toJson(): String = json.encodeToString(serializer(), this)
}

/** SPEC §11.9 */
object SleepStats {
    data class Night(val bedtimeStart: Long, val asleepAt: Long?, val alarmAt: Long?, val awakeAt: Long?, val endReason: String?)

    private val dateF = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val timeF = DateTimeFormatter.ofPattern("HH:mm")

    fun line(n: Night, zone: ZoneId = ZoneId.systemDefault()): String {
        val asleep = n.asleepAt ?: n.bedtimeStart
        val d = Instant.ofEpochMilli(asleep).atZone(zone)
        val parts = mutableListOf(dateF.format(d), timeF.format(d))
        if (n.awakeAt != null) {
            parts.add(timeF.format(Instant.ofEpochMilli(n.awakeAt).atZone(zone)))
            val min = ((n.awakeAt - asleep) / 60_000).coerceAtLeast(0)
            parts.add("%02d:%02d".format(min / 60, min % 60))
        }
        return parts.joinToString("\t")
    }

    /** lines like "10.11.2006\t05:12\t10:30\t05:17"; other lines (the desktop header) are skipped */
    fun parse(lines: List<String>, zone: ZoneId = ZoneId.systemDefault()): List<Night> {
        val out = ArrayList<Night>()
        val re = Regex("""^\s*(\d{1,2})\.(\d{1,2})\.(\d{4})\s+(\d{1,2}):(\d{2})(?:\s+(\d{1,2}):(\d{2}))?""")
        for (l in lines) {
            val m = re.find(l) ?: continue
            val g = m.groupValues
            val date = java.time.LocalDate.of(g[3].toInt(), g[2].toInt(), g[1].toInt())
            val asleep = date.atTime(g[4].toInt(), g[5].toInt()).atZone(zone)
            var awake: Long? = null
            if (g[6].isNotEmpty()) {
                var a = date.atTime(g[6].toInt(), g[7].toInt()).atZone(zone)
                if (!a.isAfter(asleep)) a = a.plusDays(1)
                awake = a.toInstant().toEpochMilli()
            }
            val ms = asleep.toInstant().toEpochMilli()
            out.add(Night(ms, ms, null, awake, if (awake != null) "imported" else null))
        }
        return out
    }
}
