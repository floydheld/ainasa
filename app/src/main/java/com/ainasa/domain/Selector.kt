package com.ainasa.domain

import kotlinx.serialization.Serializable
import java.net.URLDecoder
import java.net.URLEncoder

/** SPEC §3.5 (enasa: Mp3Kong) */
@Serializable
data class Selector(
    val artist: String? = null,
    val album: String? = null,
    val titleUni: String? = null,
    val titleFix: String? = null,
    val genre: String? = null,
) {
    enum class Kind { ARTIST, ALBUM, TITLE, SONG, GENRE, ALL, INVALID }

    val kind: Kind
        get() = when {
            artist != null && album == null && titleUni == null && titleFix == null && genre == null -> Kind.ARTIST
            artist != null && album != null && titleUni == null && titleFix == null && genre == null -> Kind.ALBUM
            artist != null && album != null && titleUni != null && titleFix != null && genre == null -> Kind.TITLE
            artist != null && album == null && titleUni != null && titleFix == null && genre == null -> Kind.SONG
            artist == null && album == null && titleUni == null && titleFix == null && genre != null -> Kind.GENRE
            artist == null && album == null && titleUni == null && titleFix == null && genre == null -> Kind.ALL
            else -> Kind.INVALID
        }

    val text: String
        get() = when (kind) {
            Kind.ARTIST -> artist!!
            Kind.ALBUM -> when {
                artist!!.isEmpty() -> album!!
                album!!.isEmpty() -> "$artist (loose songs)"
                else -> "$artist - $album"
            }
            Kind.TITLE -> "$artist - $album - ${Titles.join(titleUni!!, titleFix!!)}"
            Kind.SONG -> "$artist - $titleUni"
            Kind.GENRE -> if (genre!!.isEmpty()) Fmt.NO_GENRE else "[$genre]"
            Kind.ALL -> "all"
            Kind.INVALID -> "?"
        }

    fun matches(m: Mp3): Boolean = when (kind) {
        Kind.ARTIST -> m.artist.equals(artist, true)
        Kind.ALBUM -> (artist!!.isEmpty() || m.artist.equals(artist, true)) && m.album.equals(album, true)
        Kind.TITLE -> m.artist.equals(artist, true) && m.album.equals(album, true) &&
            m.titleUni.equals(titleUni, true) && m.titleFix.equals(titleFix, true)
        Kind.SONG -> m.artist.equals(artist, true) && m.titleUni.equals(titleUni, true)
        Kind.GENRE -> if (genre!!.isEmpty()) m.genres.isEmpty() else m.genres.any { it.equals(genre, true) }
        Kind.ALL -> true
        Kind.INVALID -> false
    }

    /** the same selector, compared case-insensitively */
    fun sameAs(o: Selector): Boolean = artist.eq(o.artist) && album.eq(o.album) && titleUni.eq(o.titleUni) && titleFix.eq(o.titleFix) && genre.eq(o.genre)

    private fun String?.eq(o: String?) = if (this == null || o == null) this == o else equals(o, true)

    /** SPEC §3.5 share link */
    fun toLink(host: String = "mp3kong.enasa"): String {
        val parts = ArrayList<String>()
        fun add(k: String, v: String?) { if (v != null) parts.add(k + "=" + URLEncoder.encode(v, "UTF-8")) }
        add("artist", artist); add("album", album); add("titleUni", titleUni); add("titleFix", titleFix); add("genre", genre)
        return "http://$host/?" + parts.joinToString("&")
    }

    companion object {
        fun artist(a: String) = Selector(artist = a)
        fun album(artist: String, album: String) = Selector(artist = artist, album = album)
        fun title(m: Mp3) = Selector(m.artist, m.album, m.titleUni, m.titleFix)
        fun song(m: Mp3) = Selector(artist = m.artist, titleUni = m.titleUni)
        fun genre(g: String) = Selector(genre = g)
        val ALL = Selector()

        val LINK_HOSTS = setOf("mp3kong.enasa", "mp3kong.ainasa")

        fun fromLink(link: String): Selector? {
            val u = try { java.net.URI(link.trim()) } catch (_: Exception) { return null }
            if (u.host?.lowercase() !in LINK_HOSTS) return null
            val q = u.rawQuery ?: return null
            val map = HashMap<String, String>()
            for (p in q.split('&')) {
                val i = p.indexOf('=')
                if (i <= 0) continue
                map[p.substring(0, i).lowercase()] = URLDecoder.decode(p.substring(i + 1), "UTF-8")
            }
            val s = Selector(map["artist"], map["album"], map["titleuni"], map["titlefix"], map["genre"])
            return if (s.kind == Kind.INVALID || s.kind == Kind.ALL) null else s
        }
    }
}

/** a list of selectors evaluated against a set of folders (enasa: FoldersMp3Kongs) */
@Serializable
data class FolderSelectors(val foldernames: List<String>, val mp3Kongs: List<Selector>)

/** SPEC §4.3 */
object InSync {
    fun diff(a: Mp3, b: Mp3): List<String> {
        val d = ArrayList<String>()
        if (!sameGenres(a.genres, b.genres)) d.add("genre")
        if (!a.artist.equals(b.artist, true)) d.add("artist")
        if (a.track != b.track) d.add("track")
        if (!a.titleUni.equals(b.titleUni, true)) d.add("titleUni")
        if (!a.titleFix.equals(b.titleFix, true)) d.add("titleFix")
        if (a.year != b.year) d.add("year")
        if (!a.album.equals(b.album, true)) d.add("album")
        return d
    }

    fun inSync(a: Mp3, b: Mp3) = diff(a, b).isEmpty()

    fun sameGenres(a: List<String>, b: List<String>) =
        a.map { it.lowercase() }.toSet() == b.map { it.lowercase() }.toSet()

    fun sameIdentity(a: Mp3, b: Mp3) = a.artist.equals(b.artist, true) && a.album.equals(b.album, true) &&
        a.titleUni.equals(b.titleUni, true) && a.titleFix.equals(b.titleFix, true)
}

/** SPEC §3.6 */
object Esteem {
    fun compute(percentages: List<Int>, limit: Int): Int {
        if (percentages.isEmpty()) return 0
        val avg = percentages.average()
        val over = percentages.count { it > limit }
        return Math.round((avg + 100.0 * over / percentages.size) / 2).toInt()
    }

    fun playInfo(dates: List<Long>, percentages: List<Int>, limit: Int): PlayInfo {
        if (dates.isEmpty()) return PlayInfo.NONE
        return PlayInfo(dates.min(), dates.max(), dates.size, compute(percentages, limit))
    }
}
