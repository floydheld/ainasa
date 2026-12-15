package com.ainasa.domain

import java.text.Collator
import java.util.Locale

/** SPEC §5.4, evaluated over the in-memory library */
object Queries {
    private val collator: Collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.SECONDARY }

    val textOrder: Comparator<String> = Comparator { a, b -> collator.compare(a, b) }

    private fun <T> cmp(sel: (T) -> String): Comparator<T> = Comparator { a, b -> collator.compare(sel(a), sel(b)) }

    val standardOrder: Comparator<Mp3> = cmp<Mp3> { it.artist }
        .thenBy { it.year }.then(cmp { it.album }).thenBy { it.track }
        .then(cmp { it.titleUni }).then(cmp { it.titleFix })

    val albumOrder: Comparator<Mp3> = compareBy<Mp3> { it.year }.then(cmp { it.album }).thenBy { it.track }
        .then(cmp { it.titleUni }).then(cmp { it.titleFix })

    val songFilesOrder: Comparator<Mp3> = compareBy<Mp3> { it.year }.then(cmp { it.album }).thenBy { it.track }.then(cmp { it.titleFix })

    /** files by selectors: union, without duplicates, ordered per selector kind */
    fun filesBySelectors(lib: Lib, folders: Collection<String>, selectors: List<Selector>): List<Mp3> {
        val base = lib.filesIn(folders)
        val seen = HashSet<Long>()
        val out = ArrayList<Mp3>()
        for (s in selectors) {
            val matched = base.filter { s.matches(it) }
            val ordered = if (s.kind == Selector.Kind.ALBUM) matched.sortedWith(albumOrder) else matched.sortedWith(standardOrder)
            for (m in ordered) if (seen.add(m.id)) out.add(m)
        }
        return out
    }

    fun filesOfSong(lib: Lib, artist: String, titleUni: String): List<Mp3> =
        lib.files.filter { it.artist.equals(artist, true) && it.titleUni.equals(titleUni, true) }.sortedWith(songFilesOrder)

    fun fileByIdentity(lib: Lib, artist: String, album: String, titleUni: String, titleFix: String): Mp3? =
        lib.files.firstOrNull {
            it.artist.equals(artist, true) && it.album.equals(album, true) &&
                it.titleUni.equals(titleUni, true) && it.titleFix.equals(titleFix, true)
        }

    fun fileByPath(lib: Lib, folder: Folder, filename: String): Mp3? =
        lib.files.firstOrNull { it.folder?.id == folder.id && it.filename.equals(filename, true) }

    // spelling lookups (SPEC §5.4)
    fun artistSpelling(lib: Lib, artist: String) = lib.files.firstOrNull { it.artist.equals(artist, true) }?.artist
        ?: lib.songs.values.firstOrNull { it.artist.equals(artist, true) }?.artist
    fun titleUniSpelling(lib: Lib, artist: String, titleUni: String) =
        lib.songs.values.firstOrNull { it.artist.equals(artist, true) && it.titleUni.equals(titleUni, true) }?.titleUni
    fun albumSpelling(lib: Lib, artist: String, album: String) =
        lib.files.firstOrNull { it.artist.equals(artist, true) && it.album.equals(album, true) }?.album
    fun albumSpelling(lib: Lib, album: String) = lib.files.firstOrNull { it.album.equals(album, true) }?.album

    fun isFullAlbum(fileCount: Int, maxTrack: Int) = fileCount > 4 && 2 * fileCount > maxTrack

    fun isAlbumCompilation(lib: Lib, album: String) =
        lib.files.filter { it.album.equals(album, true) }.map { it.artist.lowercase() }.distinct().size > 1

    fun hasAlbums(lib: Lib, artist: String) =
        lib.files.filter { it.artist.equals(artist, true) }.map { it.album.lowercase() }.distinct().size > 1

    fun distinctColors(files: Iterable<Mp3>): List<Int> = files.map { it.color }.distinct()

    // ------------------------------------------------------------------ artists

    data class ArtistRow(val artist: String, val albumCount: Int, val fileCount: Int, val colors: List<Int>) {
        val selector get() = Selector.artist(artist)
    }

    enum class Mode { ALL, FULL, LOOSE }

    fun artists(lib: Lib, folders: Collection<String>, mode: Mode, search: List<String> = emptyList()): List<ArtistRow> {
        val groups = lib.filesIn(folders).groupBy { it.artist.lowercase() }
        val rows = ArrayList<ArtistRow>()
        for ((_, files) in groups) {
            val artist = files.first().artist
            if (search.isNotEmpty() && !search.all { artist.contains(it, true) }) continue
            if (mode != Mode.ALL) {
                val hasFull = files.groupBy { it.album.lowercase() }.values.any { g -> isFullAlbum(g.size, g.maxOf { it.track }) }
                if (mode == Mode.FULL && !hasFull) continue
                if (mode == Mode.LOOSE && hasFull) continue
            }
            rows.add(ArtistRow(artist, files.map { it.album.lowercase() }.distinct().size, files.size, distinctColors(files)))
        }
        return rows.sortedWith(cmp { it.artist })
    }

    // ------------------------------------------------------------------ albums

    data class AlbumRow(val artist: String, val years: List<Int>, val album: String, val fileCount: Int, val colors: List<Int>, val maxTrack: Int) {
        val selector get() = Selector.album(artist, album)
        val yearText: String
            get() {
                val y = years.filter { it != 0 }
                return when {
                    y.isEmpty() -> ""
                    y.min() == y.max() -> "${y.min()}"
                    else -> "${y.min()}-${y.max()}"
                }
            }
        val firstYear get() = years.filter { it != 0 }.minOrNull() ?: 0
        val label get() = (if (yearText.isEmpty()) "" else "$yearText ") + album.ifEmpty { Fmt.NAMELESS_ALBUM }
    }

    enum class AlbumMode { ALL, FULL, INCOMPLETE, COMPILATIONS }

    private fun albumRow(artist: String, files: List<Mp3>) = AlbumRow(
        artist, files.map { it.year }.distinct().sorted(), files.first().album, files.size, distinctColors(files), files.maxOf { it.track },
    )

    private val albumRowOrder: Comparator<AlbumRow> = cmp<AlbumRow> { it.artist }.thenBy { it.firstYear }.then(cmp { it.album })

    /** albums with compilation detection (groups of < 4 files merged by album name), each with its files */
    fun albumGroups(lib: Lib, folders: Collection<String>): List<Pair<AlbumRow, List<Mp3>>> {
        val byArtistAlbum = lib.filesIn(folders).groupBy { it.artist.lowercase() to it.album.lowercase() }
        val rows = ArrayList<Pair<AlbumRow, List<Mp3>>>()
        val small = HashMap<String, MutableList<Mp3>>()
        for ((_, g) in byArtistAlbum) {
            if (g.size < 4) small.getOrPut(g.first().album.lowercase()) { ArrayList() }.addAll(g)
            else rows.add(albumRow(g.first().artist, g) to g)
        }
        for ((_, g) in small) {
            val artists = g.map { it.artist.lowercase() }.distinct()
            rows.add(albumRow(if (artists.size > 1) "" else g.first().artist, g) to g)
        }
        return rows
    }

    /** albums with compilation detection (groups of < 4 files merged by album name) */
    fun albums(lib: Lib, folders: Collection<String>, mode: AlbumMode): List<AlbumRow> {
        val rows = albumGroups(lib, folders).map { it.first }
        val filtered = when (mode) {
            AlbumMode.ALL -> rows
            AlbumMode.FULL -> rows.filter { isFullAlbum(it.fileCount, it.maxTrack) }
            AlbumMode.INCOMPLETE -> rows.filter { !isFullAlbum(it.fileCount, it.maxTrack) }
            AlbumMode.COMPILATIONS -> rows.filter { it.artist.isEmpty() }
        }
        return filtered.sortedWith(albumRowOrder)
    }

    fun albumsOfArtist(lib: Lib, folders: Collection<String>, artist: String): List<AlbumRow> =
        lib.filesIn(folders).filter { it.artist.equals(artist, true) }.groupBy { it.album.lowercase() }
            .map { (_, g) -> albumRow(g.first().artist, g) }
            .sortedWith(compareBy<AlbumRow> { it.firstYear }.then(cmp { it.album }))

    fun albumsSearch(lib: Lib, folders: Collection<String>, search: List<String>): List<AlbumRow> =
        lib.filesIn(folders).filter { m ->
            search.all { t -> m.album.contains(t, true) || (m.album.isNotEmpty() && m.artist.contains(t, true)) }
        }.groupBy { it.artist.lowercase() to it.album.lowercase() }
            .map { (_, g) -> albumRow(g.first().artist, g) }.sortedWith(albumRowOrder)

    // ------------------------------------------------------------------ titles

    fun titles(lib: Lib, folders: Collection<String>, byArtist: Boolean, byAlbum: Boolean, selector: Selector?): List<Mp3> {
        val base = lib.filesIn(folders).let { fs -> if (selector == null) fs else fs.filter { selector.matches(it) } }
        val order: Comparator<Mp3> = when {
            byArtist && byAlbum -> standardOrder
            byArtist -> cmp<Mp3> { it.artist }.then(cmp { it.titleUni }).then(cmp { it.titleFix })
            byAlbum -> cmp<Mp3> { it.album }.thenBy { it.track }.then(cmp { it.artist }).then(cmp { it.titleUni }).then(cmp { it.titleFix })
            else -> cmp<Mp3> { it.titleUni }.then(cmp { it.titleFix })
        }
        return base.sortedWith(order)
    }

    fun titlesSearch(lib: Lib, folders: Collection<String>, search: List<String>): List<Mp3> =
        lib.filesIn(folders).filter { m ->
            search.all { t -> m.artist.contains(t, true) || m.album.contains(t, true) || m.titleUni.contains(t, true) || m.titleFix.contains(t, true) }
        }.sortedWith(cmp<Mp3> { it.artist }.then(cmp { it.album }).thenBy { it.track }.then(cmp { it.titleUni }).then(cmp { it.titleFix }))

    // ------------------------------------------------------------------ genres

    data class GenreRow(val genre: String, val fileCount: Int, val colors: List<Int>) {
        /** null genre = files without genre */
        val label get() = genre.ifEmpty { Fmt.NO_GENRE }
        val selector get() = Selector.genre(genre)
    }

    fun genres(lib: Lib, folders: Collection<String>, search: List<String> = emptyList()): List<GenreRow> {
        val map = LinkedHashMap<String, MutableList<Mp3>>()
        val names = HashMap<String, String>()
        val none = ArrayList<Mp3>()
        for (m in lib.filesIn(folders)) {
            if (m.genres.isEmpty()) none.add(m)
            for (g in m.genres) {
                val k = g.lowercase()
                names.putIfAbsent(k, g)
                map.getOrPut(k) { ArrayList() }.add(m)
            }
        }
        val rows = map.map { (k, fs) -> GenreRow(names[k]!!, fs.size, distinctColors(fs)) }
            .filter { r -> search.all { r.genre.contains(it, true) } }
            .sortedWith(cmp { it.genre }).toMutableList()
        if (none.isNotEmpty() && search.isEmpty()) rows.add(0, GenreRow("", none.size, distinctColors(none)))
        return rows
    }

    /** files of a genre; "" = files without genre */
    fun filesOfGenre(lib: Lib, folders: Collection<String>, genre: String): List<Mp3> =
        lib.filesIn(folders).filter { m -> if (genre.isEmpty()) m.genres.isEmpty() else m.genres.any { it.equals(genre, true) } }

    // ------------------------------------------------------------------ misc

    fun countWithColors(lib: Lib, folders: Collection<String>, selector: Selector): Pair<Int, List<Int>> {
        val fs = lib.filesIn(folders).filter { selector.matches(it) }
        return fs.size to distinctColors(fs)
    }

    fun countSearch(lib: Lib, folders: Collection<String>, term: String): Pair<Int, List<Int>> {
        val fs = titlesSearch(lib, folders, term.split(' ').filter { it.isNotBlank() })
        return fs.size to distinctColors(fs)
    }

    /** songs with more than one file, ordered by artist, titleUni (SPEC §9.9) */
    fun songsWithMultipleFiles(lib: Lib): List<List<Mp3>> =
        lib.filesBySong.values.filter { it.size > 1 }
            .sortedWith(cmp<List<Mp3>> { it.first().artist }.then(cmp { it.first().titleUni }))
            .map { it.sortedWith(songFilesOrder) }

    fun searchTerms(text: String) = text.split(' ').map { it.trim() }.filter { it.isNotEmpty() }

    fun allArtists(lib: Lib) = lib.files.map { it.artist }.distinctBy { it.lowercase() }.sortedWith(textOrder)
    fun allAlbums(lib: Lib) = lib.files.map { it.album }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.sortedWith(textOrder)
}
