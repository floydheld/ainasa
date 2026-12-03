package com.ainasa.domain

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.roundToInt

/** a play event written by the tracker; [id] is filled in by the sink once the row exists */
class EventRef(@Volatile var id: Long = 0)

/** where the tracker's play events go (the database; calls are queued and executed in order) */
interface TrackerSink {
    fun insert(song: SongKey, date: Long, percentage: Int, ref: EventRef)
    fun update(ref: EventRef, percentage: Int)
    fun delete(ref: EventRef)
}

/**
 * SPEC §8 (ruleset D-14, changed 2026-11-15). Pure logic: the player reports what happens, the tracker decides.
 * The heard part is the playing time (every second the player plays counts, also repeated parts),
 * relative to the duration, so it can exceed 100 %. Every full 100 % is one play event of 100 %;
 * a rest of at least the limit is one more event (184 % with limit 84 = two events).
 * Not thread-safe; the player calls it from one thread.
 */
class Tracker(
    private val clock: () -> Long,
    private val limit: () -> Int,
    private val sink: TrackerSink,
    private val log: (String) -> Unit = {},
) {
    class Listening(
        val song: SongKey,
        var duration: Double,
        var heardSeconds: Double = 0.0,
        val events: MutableList<EventRef> = ArrayList(),
        val eventPcts: MutableList<Int> = ArrayList(),
        var provisional: Boolean = false,
        var lastCurrent: Long = 0,
    ) {
        /** heard part in percent of the duration, not limited to 100 */
        val heard: Int
            get() = if (duration <= 0) 0 else (heardSeconds * 100.0 / duration).roundToInt().coerceAtLeast(0)
    }

    var enabled = true
        private set
    var open: Listening? = null
        private set
    private val remembered = LinkedHashMap<SongKey, Listening>()

    val rememberedCount get() = remembered.size

    /** what a remembered listening looks like on the stats screen */
    class Pending(val song: SongKey, val heard: Int, val provisional: Boolean, val skipPct: Int, val expiresAt: Long, val current: Boolean)

    /**
     * the open listening of the current song and the remembered ones (set aside, provisional
     * skips), most recent first, with the time they are dropped (SPEC §14.15)
     */
    fun pending(): List<Pending> {
        prune()
        val out = ArrayList<Pending>()
        open?.let { out.add(Pending(it.song, it.heard, false, 0, 0, true)) }
        for (l in remembered.values.reversed()) {
            out.add(Pending(l.song, l.heard, l.provisional, l.eventPcts.firstOrNull() ?: 0, l.lastCurrent + KEEP_MS, false))
        }
        return out
    }

    fun setEnabled(on: Boolean) {
        if (on == enabled) return
        enabled = on
        if (!on) {
            open = null
            log("tracking off")
        } else log("tracking on")
    }

    /** the song starts or resumes playing */
    fun playing(song: SongKey, duration: Double) {
        if (!enabled) return
        prune()
        val o = open
        if (o != null && o.song == song) {
            if (duration > 0) o.duration = duration
            return
        }
        if (o != null) leave(Leave.NEUTRAL)
        val r = remembered.remove(song)
        if (r != null) {
            if (r.provisional) {
                r.events.forEach { sink.delete(it) }
                r.events.clear()
                r.eventPcts.clear()
                r.provisional = false
                log("skip withdrawn")
            } else log("continuing listening: ${r.heard}%")
            if (duration > 0) r.duration = duration
            open = r
        } else open = Listening(song, duration)
    }

    /** the player played the stretch [from, to) of the track (seconds); repeated stretches count again */
    fun heard(from: Double, to: Double) {
        val o = open ?: return
        if (!enabled || to <= from) return
        o.heardSeconds += to - from
    }

    /** the position jumped to [to]; seeking itself does not count */
    @Suppress("UNUSED_PARAMETER")
    fun seeked(to: Double) {
    }

    fun pause() {
        val o = open ?: return
        if (!enabled) {
            open = null; return
        }
        o.lastCurrent = clock()
        if (targets(o.heard, limit()).isNotEmpty()) recordOrRaise(o)
    }

    /** the current song is left; [how] must be given by whoever causes it */
    fun leave(how: Leave) {
        val o = open ?: return
        open = null
        if (!enabled) {
            log("not tracking"); return
        }
        val h = o.heard
        o.lastCurrent = clock()
        if (targets(h, limit()).isNotEmpty()) {
            // heard (at least the limit, or more than once): how it is left does not matter, never a skip
            recordOrRaise(o)
            return
        }
        when (how) {
            Leave.SKIP -> if (o.heardSeconds < ZAPPING) log("below sonar") else {
                val ref = EventRef()
                val pct = max(1, h)
                sink.insert(o.song, clock(), pct, ref)
                o.events.add(ref)
                o.eventPcts.add(pct)
                o.provisional = true
                remember(o)
                log("skip: $pct%")
            }
            Leave.END -> if (o.heardSeconds < ZAPPING) log("below sonar") else {
                val pct = max(1, h)
                sink.insert(o.song, clock(), pct, EventRef())
                log("new playevent: $pct%")
            }
            Leave.NEUTRAL -> if (o.heardSeconds > 0) {
                remember(o)
                log("set aside: $h%")
            }
        }
        prune()
    }

    /** writes the events the heard part is worth, raises those written earlier */
    private fun recordOrRaise(o: Listening) {
        val t = targets(o.heard, limit())
        for ((i, pct) in t.withIndex()) {
            if (i < o.events.size) {
                if (pct > o.eventPcts[i]) {
                    sink.update(o.events[i], pct)
                    o.eventPcts[i] = pct
                    log("playevent raised: $pct%")
                }
            } else {
                val ref = EventRef()
                sink.insert(o.song, clock(), pct, ref)
                o.events.add(ref)
                o.eventPcts.add(pct)
                log("new playevent: $pct%")
            }
        }
    }

    private fun remember(o: Listening) {
        remembered.remove(o.song)
        remembered[o.song] = o
    }

    /** drop what is older than 60 minutes or beyond the 25 most recent songs */
    fun prune() {
        val now = clock()
        val it = remembered.values.iterator()
        while (it.hasNext()) {
            val l = it.next()
            if (now - l.lastCurrent > KEEP_MS) {
                it.remove(); dropped(l)
            }
        }
        while (remembered.size > KEEP_SONGS) {
            val k = remembered.keys.first()
            dropped(remembered.remove(k)!!)
        }
    }

    private fun dropped(l: Listening) {
        if (l.provisional) log("skip final: ${l.eventPcts.firstOrNull() ?: 0}%") else log("dropped: ${l.heard}%")
    }

    // ------------------------------------------------------------------ persistence (SPEC §8.5)

    @Serializable
    data class SavedListening(
        val artist: String, val titleUni: String, val duration: Double,
        val heardSeconds: Double = 0.0, val eventIds: List<Long> = emptyList(), val eventPcts: List<Int> = emptyList(),
        val provisional: Boolean = false, val lastCurrent: Long = 0,
        // format before 2026-11-15 (one event per listening)
        val eventId: Long = 0, val eventPct: Int = 0,
    )

    @Serializable
    data class Saved(val enabled: Boolean = true, val open: SavedListening? = null, val remembered: List<SavedListening> = emptyList())

    private fun Listening.save() = SavedListening(
        song.artist, song.titleUni, duration, heardSeconds, events.map { it.id }, eventPcts.toList(), provisional, lastCurrent,
    )

    private fun SavedListening.load(): Listening {
        val ids = if (eventIds.isEmpty() && eventId != 0L) listOf(eventId) else eventIds
        val pcts = if (eventIds.isEmpty() && eventId != 0L) listOf(eventPct) else eventPcts
        return Listening(
            SongKey(artist, titleUni), duration, heardSeconds,
            ids.map { EventRef(it) }.toMutableList(), pcts.toMutableList(), provisional, lastCurrent,
        )
    }

    fun save(): Saved = Saved(enabled, open?.save(), remembered.values.map { it.save() })

    fun restore(s: Saved) {
        enabled = s.enabled
        open = s.open?.load()
        remembered.clear()
        for (l in s.remembered) remembered[SongKey(l.artist, l.titleUni)] = l.load()
    }

    companion object {
        const val ZAPPING = 5
        const val KEEP_MS = 60 * 60_000L
        const val KEEP_SONGS = 25

        /**
         * the play events a heard part [h] (percent, may exceed 100) is worth: one 100 % event per
         * full 100 %, plus the rest if it reaches the limit. A rest of 98 % or more counts as full.
         */
        fun targets(h: Int, limit: Int): List<Int> {
            var full = h / 100
            var rest = h % 100
            if (rest >= 98) {
                full++; rest = 0
            }
            val out = ArrayList<Int>()
            repeat(full) { out.add(100) }
            if (rest > 0 && rest >= limit) out.add(rest)
            return out
        }
    }
}
