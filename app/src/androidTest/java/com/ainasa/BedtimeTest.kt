package com.ainasa

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ainasa.domain.BedState
import com.ainasa.playback.Bedtime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalTime

/**
 * SPEC §19: the bedtime state machine with a fake clock (lullaby timeout between songs, prolonging,
 * alarm, snooze, dismiss, airplane trigger). Debug build: the lullaby lasts 30 s, the alarm comes 5 min later.
 */
@RunWith(AndroidJUnit4::class)
class BedtimeTest {
    private var now = 0L
    private var hour = 23
    private val g = InstrumentationRegistry.getInstrumentation().targetContext.graph
    private lateinit var core: com.ainasa.playback.PlayerCore
    private val b get() = core.bedtime

    private fun main(f: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(f)
    private fun state() = core.bedState.value

    private var savedMixes = emptyMap<String, com.ainasa.domain.MixDef?>()

    @Before
    fun setUp() {
        now = System.currentTimeMillis()
        runBlocking {
            kotlinx.coroutines.withTimeout(20_000) {
                kotlinx.coroutines.withContext(Dispatchers.Main) { g.startService() }
                core = g.awaitCore()
                core.awaitReady()
            }
            // empty bedtime mixes: nothing starts playing behind the test's back
            savedMixes = listOf("lullaby", "alarm").associateWith { g.store.read { g.store.mix(it) } }
            for (n in savedMixes.keys) g.store.saveMix(com.ainasa.domain.MixDef(n))
        }
        main {
            core.playa.clearPlaylist()
            Bedtime.ALARM_CHECK_MS = 3_600_000 // no fallback beeping during the test
            b.clock = { now }
            b.hourOfDay = { hour }
            b.forceNormal()
        }
    }

    @After
    fun tearDown() {
        main {
            b.forceNormal()
            b.cancelAlarm()
            b.clock = { System.currentTimeMillis() }
            b.hourOfDay = { LocalTime.now().hour }
            Bedtime.ALARM_CHECK_MS = 15_000
        }
        runBlocking {
            for ((n, m) in savedMixes) if (m != null) g.store.saveMix(m) else g.store.deleteMix(n)
        }
    }

    private fun start(lullabyMin: Int, alarm: Boolean) {
        runBlocking(Dispatchers.Main) { b.start(lullabyMin, if (alarm) now + 8 * 3_600_000L else 0, null, 8) }
        Thread.sleep(1500) // let the state's start-up (loading the mix, playing) finish
    }

    @Test
    fun lullabyEndsAtTheNextTrackStart() {
        start(40, alarm = true)
        assertEquals(BedState.LULLABY, state())
        main { assertFalse(core.trackingOn.value) }
        now += 20_000
        main { assertFalse(b.lullabyOver()) }
        now += 15_000
        main {
            assertTrue(b.lullabyOver())
            assertEquals(BedState.LULLABY, state()) // the lullaby only ends between songs
            core.playa.play()
            assertEquals(BedState.SLEEPING, state())
        }
    }

    @Test
    fun nextProlongsTheLullaby() {
        start(40, alarm = false)
        now += 25_000
        main { core.playa.next() }
        now += 25_000
        main { assertFalse(b.lullabyOver()) }
        now += 10_000
        main { assertTrue(b.lullabyOver()) }
    }

    @Test
    fun pauseInLullabyMeansAsleep() {
        start(40, alarm = true)
        main {
            core.playa.pause()
            assertEquals(BedState.SLEEPING, state())
        }
    }

    @Test
    fun playWhileSleepingInTheMorningIsTheAlarm() {
        start(0, alarm = true)
        assertEquals(BedState.SLEEPING, state())
        hour = 7
        main { core.playa.play() }
        assertEquals(BedState.ALARM, state())
        Thread.sleep(2000)
        main {
            core.playa.prev() // snooze
            assertEquals(BedState.ALARM, state())
        }
        Thread.sleep(3000)
        main {
            assertEquals(10, core.playa.volume)
            core.playa.pause() // dismiss
            assertEquals(BedState.NORMAL, state())
            assertTrue(core.trackingOn.value)
        }
    }

    @Test
    fun playWhileSleepingAtNightIsLullabyAgain() {
        start(0, alarm = true)
        hour = 2
        main { core.playa.play() }
        assertEquals(BedState.LULLABY, state())
    }

    @Test
    fun alarmButtonDismissesEvenWhenNothingPlays() {
        start(0, alarm = true)
        main {
            b.alarm()
            assertEquals(BedState.ALARM, state())
            if (!core.playa.isPlaying) core.playa.playPause()
            else core.playa.pause()
            assertEquals(BedState.NORMAL, state())
        }
    }

    @Test
    fun alarmWithoutBedtimeIsIgnored() = main {
        b.alarm()
        assertEquals(BedState.NORMAL, state())
    }

    @Test
    fun airplaneOffEndsBedtime() {
        start(40, alarm = true)
        main {
            b.airplaneChanged(false)
            assertEquals(BedState.NORMAL, state())
        }
    }

    @Test
    fun stateIsPersisted() {
        start(40, alarm = true)
        main { assertTrue(g.settings.bedtimeJson!!.contains("LULLABY")) }
    }
}
