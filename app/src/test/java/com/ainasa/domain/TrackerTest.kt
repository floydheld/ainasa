package com.ainasa.domain

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** SPEC §8.6 example table and the extra cases of §19 */
class TrackerTest {
    private var now = 1_000_000_000L
    private val events = LinkedHashMap<Long, Pair<SongKey, Int>>()
    private var nextId = 1L
    private var limit = 84
    private lateinit var t: Tracker

    private val sink = object : TrackerSink {
        override fun insert(song: SongKey, date: Long, percentage: Int, ref: EventRef) {
            ref.id = nextId++
            events[ref.id] = song to percentage
        }

        override fun update(ref: EventRef, percentage: Int) {
            events[ref.id] = events[ref.id]!!.first to percentage
        }

        override fun delete(ref: EventRef) {
            events.remove(ref.id)
        }
    }

    private val A = SongKey.of("a", "song a")
    private val B = SongKey.of("b", "song b")
    private val D = 240.0 // 4:00

    @Before
    fun setUp() {
        t = Tracker({ now }, { limit }, sink)
    }

    /** plays [from, to) seconds in real time */
    private fun play(song: SongKey, from: Double, to: Double) {
        t.playing(song, D)
        var p = from
        while (p < to) {
            val n = minOf(to, p + 0.5)
            t.heard(p, n)
            now += ((n - p) * 1000).toLong()
            p = n
        }
    }

    private fun pcts(song: SongKey) = events.values.filter { it.first == song }.map { it.second }

    @Test
    fun playsToTheEnd() {
        play(A, 0.0, D); t.leave(Leave.END)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun ninetyPercentThenNext() {
        play(A, 0.0, 216.0); t.leave(Leave.SKIP)
        assertEquals(listOf(90), pcts(A))
    }

    @Test
    fun pauseAt90ResumeEnd() {
        play(A, 0.0, 216.0); t.pause()
        assertEquals(listOf(90), pcts(A))
        play(A, 216.0, D); t.leave(Leave.END)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun skipAfterOneMinute() {
        play(A, 0.0, 60.0); t.leave(Leave.SKIP)
        assertEquals(listOf(25), pcts(A))
    }

    @Test
    fun nextAfterThreeSeconds() {
        play(A, 0.0, 3.0); t.leave(Leave.SKIP)
        assertEquals(emptyList<Int>(), pcts(A))
    }

    @Test
    fun pauseThenNext() {
        play(A, 0.0, 60.0); t.pause(); t.leave(Leave.NEUTRAL)
        assertEquals(emptyList<Int>(), pcts(A))
    }

    @Test
    fun pauseThenNewMixAnHourLater() {
        play(A, 0.0, 60.0); t.pause()
        now += 3_600_000
        t.leave(Leave.NEUTRAL)
        assertEquals(emptyList<Int>(), pcts(A))
    }

    @Test
    fun pauseResumedNextMorning() {
        play(A, 0.0, 60.0); t.pause()
        now += 10 * 3_600_000L
        play(A, 60.0, D); t.leave(Leave.END)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun previousThenBackToB() {
        play(A, 0.0, D); t.leave(Leave.END)
        play(B, 0.0, 96.0); t.leave(Leave.NEUTRAL) // previous at 40 %
        play(A, 0.0, D); t.leave(Leave.END)
        play(B, 0.0, D); t.leave(Leave.END)
        assertEquals(listOf(100, 100), pcts(A))
        assertEquals(listOf(100), pcts(B))
    }

    @Test
    fun skipByMistakeWithdrawn() {
        play(B, 0.0, 48.0); t.leave(Leave.SKIP)
        assertEquals(listOf(20), pcts(B))
        play(B, 0.0, D); t.leave(Leave.END)
        assertEquals(listOf(100), pcts(B))
    }

    @Test
    fun skipNeverCameBack() {
        play(B, 0.0, 48.0); t.leave(Leave.SKIP)
        now += 2 * 3_600_000L
        t.prune()
        assertEquals(listOf(20), pcts(B))
    }

    @Test
    fun phoneCall() {
        play(A, 0.0, 100.0); t.pause()
        now += 600_000
        play(A, 100.0, D); t.leave(Leave.END)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun seekOverTheMiddle() {
        play(A, 0.0, 30.0)
        t.seeked(210.0)
        play(A, 210.0, D); t.leave(Leave.END)
        assertEquals(listOf(25), pcts(A))
    }

    @Test
    fun favouritePartThreeTimes() {
        play(A, 0.0, 120.0)
        t.seeked(60.0); play(A, 60.0, 120.0)
        t.seeked(60.0); play(A, 60.0, D)
        t.leave(Leave.END)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun heardTwiceBySeekingToStart() {
        play(A, 0.0, D)
        t.seeked(0.0)
        play(A, 0.0, D); t.leave(Leave.END)
        assertEquals(listOf(100, 100), pcts(A))
    }

    @Test
    fun tappedAnotherSongAt50() {
        play(A, 0.0, 120.0); t.leave(Leave.NEUTRAL)
        assertEquals(emptyList<Int>(), pcts(A))
    }

    @Test
    fun trackingOff() {
        t.setEnabled(false)
        play(A, 0.0, D); t.leave(Leave.END)
        play(B, 0.0, 60.0); t.leave(Leave.SKIP)
        assertEquals(0, events.size)
    }

    @Test
    fun trackingOffMidSongDoesNotCount() {
        play(A, 0.0, 120.0)
        t.setEnabled(false)
        play(A, 120.0, D)
        t.setEnabled(true)
        t.leave(Leave.END)
        assertEquals(0, events.size)
    }

    @Test
    fun ninetyEightBecomesHundred() {
        play(A, 0.0, 236.0); t.leave(Leave.SKIP)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun setAsideExpiresAfterAnHour() {
        play(B, 0.0, 96.0); t.leave(Leave.NEUTRAL)
        now += 61 * 60_000L
        play(B, 0.0, 96.0); t.leave(Leave.SKIP)
        assertEquals(listOf(40), pcts(B))
    }

    @Test
    fun setAsideWithinAnHourContinues() {
        play(B, 0.0, 96.0); t.leave(Leave.NEUTRAL)
        now += 30 * 60_000L
        play(B, 96.0, 192.0); t.leave(Leave.SKIP)
        assertEquals(listOf(80), pcts(B))
    }

    @Test
    fun provisionalSkipBecomesFinal() {
        play(B, 0.0, 48.0); t.leave(Leave.SKIP)
        now += 61 * 60_000L
        play(B, 0.0, D); t.leave(Leave.END)
        assertEquals(listOf(20, 100), pcts(B))
    }

    @Test
    fun atMost25Remembered() {
        for (i in 0 until 30) {
            val s = SongKey.of("x", "s$i")
            play(s, 0.0, 30.0); t.leave(Leave.NEUTRAL)
        }
        assertEquals(25, t.rememberedCount)
    }

    @Test
    fun restartMidSong() {
        play(A, 0.0, 120.0); t.pause()
        val saved = t.save()
        val t2 = Tracker({ now }, { limit }, sink)
        t2.restore(saved)
        t = t2
        play(A, 120.0, D); t.leave(Leave.END)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun restartAfterEventDoesNotDouble() {
        play(A, 0.0, 216.0); t.pause()
        val t2 = Tracker({ now }, { limit }, sink)
        t2.restore(t.save())
        t = t2
        play(A, 216.0, D); t.leave(Leave.END)
        assertEquals(listOf(100), pcts(A))
    }

    // ------------------------------------------------------------------ playing time counts (D-14 change 2026-11-15)

    @Test
    fun hundredFortyIsOnce() {
        play(A, 0.0, D); t.seeked(0.0); play(A, 0.0, 96.0); t.leave(Leave.SKIP)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun hundredEightyFourIsTwice() {
        play(A, 0.0, D); t.seeked(0.0); play(A, 0.0, 201.6); t.leave(Leave.SKIP)
        assertEquals(listOf(100, 84), pcts(A))
    }

    @Test
    fun neverASkipAboveHundred() {
        play(A, 0.0, D); t.seeked(0.0); play(A, 0.0, 30.0); t.leave(Leave.SKIP)
        assertEquals(listOf(100), pcts(A))
        assertEquals(0, t.rememberedCount)
    }

    @Test
    fun pauseAt90ThenAlmostTwice() {
        play(A, 0.0, 216.0); t.pause()
        assertEquals(listOf(90), pcts(A))
        play(A, 216.0, D); t.seeked(0.0); play(A, 0.0, 216.0); t.leave(Leave.SKIP)
        assertEquals(listOf(100, 90), pcts(A))
    }

    @Test
    fun repeatingAPartCounts() {
        play(A, 0.0, 120.0)
        t.seeked(0.0); play(A, 0.0, 120.0)
        t.leave(Leave.SKIP)
        assertEquals(listOf(100), pcts(A))
    }

    @Test
    fun targets() {
        assertEquals(emptyList<Int>(), Tracker.targets(83, 84))
        assertEquals(listOf(84), Tracker.targets(84, 84))
        assertEquals(listOf(100), Tracker.targets(98, 84))
        assertEquals(listOf(100), Tracker.targets(140, 84))
        assertEquals(listOf(100, 84), Tracker.targets(184, 84))
        assertEquals(listOf(100, 100), Tracker.targets(199, 84))
        assertEquals(listOf(100, 100, 100), Tracker.targets(300, 84))
    }

    @Test
    fun pendingListsOpenSetAsideAndSkips() {
        play(A, 0.0, 96.0); t.leave(Leave.NEUTRAL) // set aside at 40 %
        play(B, 0.0, 48.0); t.leave(Leave.SKIP) // provisional skip 20 %
        t.playing(A, D) // A comes back: open again
        val p = t.pending()
        assertEquals(listOf(A, B), p.map { it.song })
        assertEquals(true, p[0].current)
        assertEquals(40, p[0].heard)
        assertEquals(true, p[1].provisional)
        assertEquals(20, p[1].skipPct)
        assertEquals(now + Tracker.KEEP_MS, p[1].expiresAt)
        now += Tracker.KEEP_MS + 1
        assertEquals(listOf(A), t.pending().map { it.song })
    }
}
