package com.ainasa.playback

import com.ainasa.AppGraph
import com.ainasa.BuildConfig
import com.ainasa.domain.BedState
import com.ainasa.domain.EventRef
import com.ainasa.domain.SongKey
import com.ainasa.domain.Tracker
import com.ainasa.domain.TrackerSink
import com.ainasa.work.Backups
import com.ainasa.work.Flows
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The player and everything around it, owned by the [PlaybackService] (SPEC §2.3): queue, tracker,
 * bedtime, Bluetooth, volume, audio hints, and the workflows that need them. Its parts reach each
 * other through the core; nothing here is global. Main thread only.
 */
class PlayerCore(val service: PlaybackService, val g: AppGraph) {
    val ctx get() = service

    // published state (SPEC §7.9 flags)
    val bedState = MutableStateFlow(BedState.NORMAL)
    val trackingOn = MutableStateFlow(true)
    val airplane = MutableStateFlow(false)
    val btEnabled = MutableStateFlow(false)

    /** the connected A2DP output (address) */
    val output = MutableStateFlow<String?>(null)

    private val _ready = MutableStateFlow(false)

    /** the queue is restored: the core can be used */
    val ready: StateFlow<Boolean> = _ready

    val hints = AudioHints(this)
    val tracker = Tracker({ System.currentTimeMillis() }, { g.settings.playEventLimit }, TrackerDb(), { g.log.info(it) })
    val bt = Bt(this)
    val sysVolume = SysVolume(this)
    val playa = Playa(this)
    val bedtime = Bedtime(this)
    val flows = Flows(this)
    val backups = Backups(this)

    private val jobs = ArrayList<Job>()

    fun start() {
        if (BuildConfig.DEBUG && g.settings.queueJson == null) tracker.setEnabled(false)
        // the bedtime state at once: an alarm that started the service must find it
        bedtime.restore()
        jobs += g.scope.launch {
            g.awaitLibrary()
            playa.restore()
            if (bedState.value != BedState.NORMAL) playa.setTracking(false)
            _ready.value = true
            Widget.update(ctx, this@PlayerCore)
        }
        jobs += g.scope.launch { g.store.lib.collect { playa.libChanged(it) } }
    }

    suspend fun awaitReady() {
        ready.first { it }
    }

    fun release() {
        jobs.forEach { it.cancel() }
        bedtime.stopFade()
        playa.release()
        hints.release()
    }

    /** the tracker's play events go to the database, in order */
    private inner class TrackerDb : TrackerSink {
        private val suspendOps = Channel<suspend () -> Unit>(Channel.UNLIMITED)

        init {
            g.scope.launch {
                for (op in suspendOps) {
                    try {
                        op()
                    } catch (e: Exception) {
                        g.log.severe("writing a playevent failed: ${e.message}", e)
                    }
                }
            }
        }

        override fun insert(song: SongKey, date: Long, percentage: Int, ref: EventRef) {
            suspendOps.trySend {
                val m = g.store.lib.value.files.firstOrNull { it.songKey() == song }
                ref.id = g.store.insertPlayevent(m?.artist ?: song.artist, m?.titleUni ?: song.titleUni, date, percentage)
                playa.saveSoon()
            }
        }

        override fun update(ref: EventRef, percentage: Int) {
            suspendOps.trySend { if (ref.id != 0L) g.store.updatePlayevent(ref.id, percentage) }
        }

        override fun delete(ref: EventRef) {
            suspendOps.trySend { if (ref.id != 0L) g.store.deletePlayevent(ref.id) }
        }
    }
}
