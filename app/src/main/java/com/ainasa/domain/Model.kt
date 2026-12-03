package com.ainasa.domain

/** SPEC §3.1. Paths always end with '/'. */
data class Folder(val id: Long, val name: String, val path: String, val color: Int)

/** SPEC §3.6 */
data class PlayInfo(val loadDate: Long, val playDate: Long, val playCount: Int, val esteem: Int) {
    companion object {
        val NONE = PlayInfo(0, 0, 0, 0)
    }
}

/** SPEC §3.2 (enasa: Mp3). id = 0: not in the database. */
data class Mp3(
    val id: Long = 0,
    val songId: Long = 0,
    val artist: String = "",
    val titleUni: String = "",
    val titleFix: String = "",
    val album: String = "",
    val track: Int = 0,
    val year: Int = 0,
    val genres: List<String> = emptyList(),
    val duration: Double = 0.0,
    val folder: Folder? = null,
    val filename: String = "",
    val playInfo: PlayInfo = PlayInfo.NONE,
) {
    val fullPath: String get() = (folder?.path ?: "") + filename
    val color: Int get() = folder?.color ?: 0
    val title: String get() = Titles.join(titleUni, titleFix)

    fun withTitle(full: String): Mp3 {
        val (u, f) = Titles.split(full)
        return copy(titleUni = u, titleFix = f)
    }

    /** the six editable fields of another version of this file */
    fun withTagsOf(o: Mp3): Mp3 = copy(
        artist = o.artist, titleUni = o.titleUni, titleFix = o.titleFix, album = o.album,
        track = o.track, year = o.year, genres = o.genres,
    )

    fun songKey(): SongKey = SongKey.of(artist, titleUni)
}

/** a song = (artist, titleUni), compared case-insensitively (SPEC §3.3) */
data class SongKey(val artist: String, val titleUni: String) {
    companion object {
        fun of(artist: String, titleUni: String) = SongKey(artist.trim().lowercase(), titleUni.trim().lowercase())
    }
}

data class Playevent(val id: Long, val songId: Long, val date: Long, val percentage: Int)

/** SPEC §5.4 (folders, songs, files, genres in memory; the database is the persistent store) */
class Lib(
    val folders: List<Folder>,
    val files: List<Mp3>,
    val songs: Map<Long, SongKeyRow>,
    val approvedDuplicates: Set<Long>,
    val version: Long,
) {
    val byId: Map<Long, Mp3> = files.associateBy { it.id }
    private val folderByName: Map<String, Folder> = folders.associateBy { it.name.lowercase() }

    /** folders are named case-insensitively */
    fun folder(name: String): Folder? = folderByName[name.lowercase()]
    val filesBySong: Map<Long, List<Mp3>> = files.groupBy { it.songId }
    val songIdByKey: Map<SongKey, Long> by lazy { songs.values.associate { SongKey.of(it.artist, it.titleUni) to it.id } }

    fun filesIn(folderNames: Collection<String>): List<Mp3> {
        val s = folderNames.map { it.lowercase() }.toSet()
        if (folders.all { it.name.lowercase() in s }) return files
        return files.filter { it.folder?.name?.lowercase() in s }
    }

    companion object {
        val EMPTY = Lib(emptyList(), emptyList(), emptyMap(), emptySet(), 0)
    }
}

data class SongKeyRow(val id: Long, val artist: String, val titleUni: String)

enum class BedState(val label: String) { NORMAL("normal"), LULLABY("lullaby"), SLEEPING("sleeping"), ALARM("alarm") }

/** how the current song is left (SPEC §8.3) */
enum class Leave { SKIP, END, NEUTRAL }
