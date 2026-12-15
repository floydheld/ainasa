package com.ainasa.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/** SPEC §10.5 */
@Serializable
data class FilterFactors(
    val minLoadDate: Double = 0.0, val maxLoadDate: Double = 1.0,
    val minPlayDate: Double = 0.0, val maxPlayDate: Double = 1.0,
    val minPlayCount: Double = 0.0, val maxPlayCount: Double = 1.0,
    val minEsteem: Double = 0.0, val maxEsteem: Double = 1.0,
)

@Serializable
data class Sorting(
    val sortByLoadDate: Int = 0,
    val sortByPlayDate: Int = 0,
    val sortByPlayCount: Int = 0,
    val sortByEsteem: Int = 0,
    val sortRandomly: Double = 0.0,
)

@Serializable
data class MixDef(
    val name: String? = null,
    val foldersMp3KongsList: List<FolderSelectors> = emptyList(),
    val filterFactors: FilterFactors = FilterFactors(),
    val sorting: Sorting = Sorting(),
) {
    /** adding selectors with a folder set that already exists appends to that entry (SPEC §10.1) */
    fun addSources(folders: List<String>, selectors: List<Selector>): MixDef {
        val key = folders.map { it.lowercase() }.toSet()
        val list = foldersMp3KongsList.toMutableList()
        val i = list.indexOfFirst { fs -> fs.foldernames.map { it.lowercase() }.toSet() == key }
        if (i >= 0) {
            val existing = list[i]
            list[i] = existing.copy(mp3Kongs = existing.mp3Kongs + selectors.filter { s -> existing.mp3Kongs.none { it.sameAs(s) } })
        } else list.add(FolderSelectors(folders, selectors))
        return copy(foldersMp3KongsList = list)
    }

    fun removeSource(entry: Int, selector: Int): MixDef {
        val list = foldersMp3KongsList.toMutableList()
        val e = list[entry]
        val sel = e.mp3Kongs.toMutableList().also { it.removeAt(selector) }
        if (sel.isEmpty()) list.removeAt(entry) else list[entry] = e.copy(mp3Kongs = sel)
        return copy(foldersMp3KongsList = list)
    }

    val hasSources get() = foldersMp3KongsList.any { it.mp3Kongs.isNotEmpty() }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = true }
        fun fromJson(s: String): MixDef = json.decodeFromString(serializer(), s)
        fun listFromJson(s: String): List<MixDef> = json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(serializer()), s)
        fun listToJson(l: List<MixDef>): String = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(serializer()), l)
    }

    fun toJson(): String = json.encodeToString(serializer(), this)
}

/** SPEC §10.4 */
object GenreMixes {
    val DEFAULTS: List<Pair<String, Sorting>> = listOf(
        "best" to Sorting(0, -1, 1, 1, 0.0),
        "new" to Sorting(1, -1, 0, 0, 0.0),
        "new & hot" to Sorting(1, -1, 1, 1, 0.0),
        "neglected hits" to Sorting(0, -1, -1, 1, 0.0),
        "-often" to Sorting(0, -1, -1, 0, 0.0),
        "-recently" to Sorting(0, -1, 0, 0, 0.0),
        "rnd" to Sorting(0, 0, 0, 0, 1.0),
    )
}

/** SPEC §10.3 defaults for the bedtime mixes */
object BedtimeMixes {
    val LULLABY_GENRES = listOf("ambient", "dreaming", "klassik", "blues", "easy listening", "unto di haut", "melancholisch")
    val ALARM_GENRES = listOf(
        "allegro", "alternative", "geil", "hit me", "groove", "rock", "hard rock", "alternative rock",
        "southern rock", "misc joy", "pop", "punk",
    )
    val SORTING = Sorting(sortByLoadDate = 1, sortByPlayDate = -1, sortRandomly = 0.4)

    fun create(name: String, primaryFolder: String, genres: List<String>, existingGenres: Collection<String>): MixDef {
        val have = existingGenres.map { it.lowercase() }.toSet()
        val sel = genres.filter { it.lowercase() in have }.map { Selector.genre(it) }
        return MixDef(name, if (sel.isEmpty()) emptyList() else listOf(FolderSelectors(listOf(primaryFolder), sel)), FilterFactors(), SORTING)
    }
}

/** SPEC §10.2 */
class MixEngine(private val random: () -> Double = { Math.random() }) {
    data class Ranked(
        val file: Mp3, val passes: Boolean, val ranking: Double,
        val fLoad: Double, val fPlay: Double, val fCount: Double, val fEsteem: Double, val fRnd: Double,
    ) {
        val rankingText: String
            get() = "${pct(ranking)}% (${pct(fLoad)} ⋅ ${pct(fPlay)} ⋅ ${pct(fCount)} ⋅ ${pct(fEsteem)} ⋅ ${pct(fRnd)})"

        private fun pct(d: Double) = (d * 100).roundToInt()
    }

    data class Ranges(
        val minLoad: Long?, val maxLoad: Long?, val minPlay: Long?, val maxPlay: Long?,
        val minCount: Int, val maxCount: Int, val minEsteem: Int, val maxEsteem: Int,
    )

    data class Result(val ranked: List<Ranked>, val ranges: Ranges?, val bounds: Bounds?) {
        val files: List<Mp3> get() = ranked.filter { it.passes }.take(LIMIT).map { it.file }
        val shown: List<Ranked> get() = ranked.filter { it.passes }.take(LIMIT)
    }

    /** absolute bounds of the filter (for the captions in the mix editor) */
    data class Bounds(
        val loadLo: Double?, val loadHi: Double?, val playLo: Double?, val playHi: Double?,
        val countLo: Double, val countHi: Double, val esteemLo: Double, val esteemHi: Double,
    )

    private val randoms = HashMap<Long, Double>()
    private var lastRandom = -1.0

    fun candidates(lib: Lib, mix: MixDef): List<Mp3> {
        val seen = HashSet<Long>()
        val out = ArrayList<Mp3>()
        for (fs in mix.foldersMp3KongsList) for (m in Queries.filesBySelectors(lib, fs.foldernames, fs.mp3Kongs)) if (seen.add(m.id)) out.add(m)
        return out
    }

    fun evaluate(lib: Lib, mix: MixDef): Result = evaluate(candidates(lib, mix), mix.filterFactors, mix.sorting)

    fun evaluate(cands: List<Mp3>, ff: FilterFactors, s: Sorting): Result {
        if (cands.isEmpty()) return Result(emptyList(), null, null)
        if (s.sortRandomly != lastRandom) {
            randoms.clear(); lastRandom = s.sortRandomly
        }
        val loads = cands.map { it.playInfo.loadDate }.filter { it != 0L }
        val plays = cands.map { it.playInfo.playDate }.filter { it != 0L }
        val r = Ranges(
            loads.minOrNull()?.minus(1), loads.maxOrNull()?.plus(1),
            plays.minOrNull()?.minus(1), plays.maxOrNull()?.plus(1),
            cands.minOf { it.playInfo.playCount }, cands.maxOf { it.playInfo.playCount } + 1,
            cands.minOf { it.playInfo.esteem }, cands.maxOf { it.playInfo.esteem } + 1,
        )
        fun bound(f: Double, min: Double, max: Double) = f * (max - min) + min
        val b = Bounds(
            r.minLoad?.let { bound(ff.minLoadDate, it.toDouble(), r.maxLoad!!.toDouble()) },
            r.minLoad?.let { bound(ff.maxLoadDate, it.toDouble(), r.maxLoad!!.toDouble()) },
            r.minPlay?.let { bound(ff.minPlayDate, it.toDouble(), r.maxPlay!!.toDouble()) },
            r.minPlay?.let { bound(ff.maxPlayDate, it.toDouble(), r.maxPlay!!.toDouble()) },
            bound(ff.minPlayCount, r.minCount.toDouble(), r.maxCount.toDouble()),
            bound(ff.maxPlayCount, r.minCount.toDouble(), r.maxCount.toDouble()),
            bound(ff.minEsteem, r.minEsteem.toDouble(), r.maxEsteem.toDouble()),
            bound(ff.maxEsteem, r.minEsteem.toDouble(), r.maxEsteem.toDouble()),
        )
        val ranked = cands.map { m ->
            val p = m.playInfo
            val out = (p.loadDate != 0L && b.loadLo != null && (p.loadDate < b.loadLo || p.loadDate > b.loadHi!!)) ||
                (p.playDate != 0L && b.playLo != null && (p.playDate < b.playLo || p.playDate > b.playHi!!)) ||
                p.playCount < b.countLo || p.playCount > b.countHi ||
                p.esteem < b.esteemLo || p.esteem > b.esteemHi
            val fLoad = factor(s.sortByLoadDate, r.minLoad?.toDouble(), r.maxLoad?.toDouble(), p.loadDate.toDouble(), p.playCount == 0, 1.0, 0.0)
            val fPlay = factor(s.sortByPlayDate, r.minPlay?.toDouble(), r.maxPlay?.toDouble(), p.playDate.toDouble(), p.playCount == 0, 0.0, 1.0)
            val fCount = factor(s.sortByPlayCount, r.minCount.toDouble(), r.maxCount.toDouble(), p.playCount.toDouble(), p.playCount == 0, 0.0, 1.0)
            val fEst = factor(s.sortByEsteem, r.minEsteem.toDouble(), r.maxEsteem.toDouble(), p.esteem.toDouble(), p.esteem == 0, 1.0, 0.0)
            val rv = s.sortRandomly
            val fRnd = if (rv == 0.0) 1.0 else 1 - rv + randoms.getOrPut(m.id) { random() } * rv
            Ranked(m, !out, fLoad * fPlay * fCount * fEst * fRnd, fLoad, fPlay, fCount, fEst, fRnd)
        }
        val order = compareByDescending<Ranked> { it.passes }.thenByDescending { it.ranking }
            .then(Comparator { a, c -> Queries.textOrder.compare(a.file.artist, c.file.artist) })
            .then(Comparator { a, c -> Queries.textOrder.compare(a.file.album, c.file.album) })
            .thenBy { it.file.track }
            .then(Comparator { a, c -> Queries.textOrder.compare(a.file.titleUni, c.file.titleUni) })
            .then(Comparator { a, c -> Queries.textOrder.compare(a.file.titleFix, c.file.titleFix) })
        return Result(ranked.sortedWith(order), r, b)
    }

    companion object {
        const val LIMIT = 84

        /**
         * sort factor per SPEC §10.2 table. [specialPlus]/[specialMinus]: value for the special case
         * (never played / esteem 0) with +1 / -1.
         */
        fun factor(dir: Int, min: Double?, max: Double?, v: Double, special: Boolean, specialPlus: Double, specialMinus: Double): Double {
            if (dir == 0 || min == null || max == null) return 1.0
            val span = max - min
            if (span == 0.0) return 1.0
            if (special) return if (dir > 0) specialPlus else specialMinus
            return if (dir > 0) 1 - (max - v) / span else (max - v) / span
        }
    }
}
