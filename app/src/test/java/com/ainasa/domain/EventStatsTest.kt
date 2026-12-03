package com.ainasa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class EventStatsTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val day = EventStats.DAY
    private val t0 = LocalDate.of(2020, 1, 6).atStartOfDay(utc).toInstant().toEpochMilli() // a Monday
    private val now = t0 + 1000 * day

    private fun ev(song: Long, d: Double, pct: Int = 100) = Ev(song, t0 + (d * day).toLong(), pct)

    @Test
    fun songSummary() {
        val s = EventStats.songs(listOf(ev(1, 0.0), ev(1, 10.0, 20), ev(1, 400.0), ev(1, 401.0, 90)), 84).single()
        assertEquals(4, s.count)
        assertEquals(3, s.plays)
        assertEquals(1, s.skips)
        // esteem: mean of the average (77.5) and the share above the limit (75)
        assertEquals(76, s.esteem)
        assertEquals(390 * day to t0 + 400 * day, s.comeback)
    }

    @Test
    fun comebackNeedsAPlay() {
        val s = EventStats.songs(listOf(ev(1, 0.0), ev(1, 500.0, 10)), 84).single()
        assertEquals(null, s.comeback)
    }

    @Test
    fun highlights() {
        val events = ArrayList<Ev>()
        repeat(12) { events.add(ev(1, it.toDouble())) } // favourite, long ago
        repeat(3) { events.add(ev(2, 995.0 + it * 0.1)) } // three times on one day, recently
        repeat(6) { events.add(ev(3, 990.0 + it, if (it < 4) 10 else 100)) } // skipped a lot
        val h = EventStats.highlights(EventStats.songs(events, 84), now, utc).associateBy { it.title }
        assertEquals(1L, h.getValue("most played").rows.first().songId)
        assertEquals(2L, h.getValue("most played in the last 30 days").rows.first().songId)
        assertEquals(listOf(1L), h.getValue("forgotten favourites").rows.map { it.songId })
        assertEquals(2L, h.getValue("most often played on one day").rows.first().songId)
        assertEquals(3L, h.getValue("most skipped").rows.first().songId)
        assertEquals("66% of 6", h.getValue("skipped most often (5+ events)").rows.first().value)
        assertEquals(3L, h.getValue("lowest esteem (5+ events)").rows.first().songId)
        assertTrue("biggest comebacks" !in h)
    }

    @Test
    fun gapsAndClock() {
        assertEquals(listOf(day, 2 * day), EventStats.gaps(listOf(t0 + 3 * day, t0, t0 + day)))
        val c = EventStats.clock(listOf(ev(1, 0.5), ev(1, 6.5, 10)), 84, utc) // Monday 12:00, Sunday 12:00 skip
        assertEquals(1, c[0][0][12])
        assertEquals(1, c[0][6][12])
        assertEquals(0, c[1][0][12])
        assertEquals(1, c[1][6][12])
    }

    @Test
    fun levels() {
        val th = EventStats.levels(listOf(1, 1, 2, 3, 4, 5, 8, 50))
        assertEquals(0, EventStats.level(0, th))
        assertEquals(1, EventStats.level(1, th))
        assertEquals(4, EventStats.level(50, th))
        assertTrue(EventStats.level(4, th) in 2..3)
    }
}
