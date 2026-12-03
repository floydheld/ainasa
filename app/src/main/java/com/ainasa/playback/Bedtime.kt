package com.ainasa.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

import com.ainasa.BuildConfig
import com.ainasa.data.Settings
import com.ainasa.domain.BedState
import com.ainasa.domain.BedtimeMixes
import com.ainasa.domain.MixEngine
import com.ainasa.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalTime

/** SPEC §11 bedtime state machine (enasa: StateManaga) */
class Bedtime(private val core: PlayerCore) {
    private val g get() = core.g
    private val ctx get() = core.ctx
    @Serializable
    data class Saved(
        val state: BedState = BedState.NORMAL,
        val lullabyEnd: Long = 0,
        val lullabyMs: Long = 0,
        val alarmAt: Long = 0,
        val queueIds: List<Long> = emptyList(),
        val queueOrigins: List<String> = emptyList(),
        val sleepLogId: Long = 0,
        val position: Double = 0.0,
        /** phone media volume (percent) before bedtime, restored when it ends; -1 = none */
        val phoneVolume: Int = -1,
    )

    private var s = Saved()

    /** time source; replaced by tests (SPEC §19) */
    var clock: () -> Long = { System.currentTimeMillis() }
    var hourOfDay: () -> Int = { LocalTime.now().hour }
    val state get() = s.state
    val alarmAt get() = s.alarmAt
    val lullabyEnd get() = s.lullabyEnd

    // ------------------------------------------------------------------ fader (SPEC §7.4)

    private var fadeJob: Job? = null

    fun fade(target: Int, durationMs: Long, then: (() -> Unit)? = null) {
        fadeJob?.cancel()
        fadeJob = g.scope.launch {
            val from = core.playa.volume
            val steps = kotlin.math.abs(target - from)
            if (steps > 0) {
                val interval = maxOf(50L, durationMs / steps)
                var v = from
                while (isActive && v != target) {
                    v += if (target > v) 1 else -1
                    core.playa.setVolume(v)
                    delay(interval)
                }
            }
            then?.invoke()
        }
    }

    fun stopFade() {
        fadeJob?.cancel(); fadeJob = null
    }

    // ------------------------------------------------------------------ persistence (SPEC §11.8)

    private fun persist() = g.settings.set(Settings.K.Bedtime, json.encodeToString(Saved.serializer(), s))

    fun restore() {
        val js = g.settings.bedtimeJson ?: return
        try {
            s = json.decodeFromString(Saved.serializer(), js)
        } catch (_: Exception) {
            return
        }
        core.bedState.value = s.state
        if (s.state != BedState.NORMAL) {
            core.playa.setTracking(false)
            g.log.info("bedtime state restored: ${s.state.label}")
            if (s.alarmAt > clock()) schedule(s.alarmAt)
        }
    }

    // ------------------------------------------------------------------ starting (SPEC §11.2)

    /** [lullabyMin] 0 = none; [wakeAt] 0 = no alarm */
    suspend fun start(lullabyMin: Int, wakeAt: Long, btAddress: String?, fadeMin: Int) {
        val now = clock()
        var lul = lullabyMin * 60_000L
        var wake = wakeAt
        var fade = fadeMin
        if (BuildConfig.DEBUG) {
            if (lul > 0) lul = 30_000
            if (wake > 0) wake = now + lul + 5 * 60_000
            fade = 2
        }
        g.settings.set(Settings.K.BtDeviceAddress, btAddress)
        g.settings.set(Settings.K.FadeDur, fade)
        val remaining = core.playa.remainingPlaylist()
        val logId = try { g.store.sleepLogStart(now) } catch (_: Exception) { 0L }
        s = s.copy(
            lullabyMs = lul, lullabyEnd = now + lul, alarmAt = if (wake > 0) wake else 0,
            queueIds = if (wake > 0) remaining.map { it.id } else emptyList(),
            queueOrigins = if (wake > 0) remaining.map { it.origin } else emptyList(),
            sleepLogId = logId, position = core.playa.position,
            phoneVolume = if (s.state == BedState.NORMAL) core.sysVolume.percent else s.phoneVolume,
        )
        if (wake > 0) schedule(wake) else cancelAlarm()
        Notifications.cancelBedtimeQuestion(ctx)
        transition(if (lul > 0) BedState.LULLABY else BedState.SLEEPING)
    }

    // ------------------------------------------------------------------ transitions

    /** compute, then commit, then act (SPEC §18 point 18) */
    private fun transition(to: BedState, reason: String? = null) {
        val from = s.state
        val phoneVolume = s.phoneVolume.takeIf { it >= 0 }
        if (from == to) return
        g.log.info("----------------------  state transition: ${from.label} -> ${to.label}  ----------------------")
        s = s.copy(state = to)
        core.bedState.value = to
        persist()
        stopFade()
        snoozeJob?.cancel()
        when (to) {
            BedState.LULLABY -> enterLullaby(from)
            BedState.SLEEPING -> enterSleeping(from)
            BedState.ALARM -> enterAlarm()
            BedState.NORMAL -> enterNormal(from, reason ?: "manual")
        }
        core.sysVolume.recall(phoneVolume)
    }

    private fun mixFiles(name: String, create: List<String>): List<com.ainasa.domain.Mp3> {
        val store = g.store
        var mix = store.mix(name)
        if (mix == null) {
            val prim = g.primaryFolder ?: return emptyList()
            val genres = store.lib.value.files.flatMap { it.genres }
            mix = BedtimeMixes.create(name, prim.name, create, genres)
        }
        return MixEngine().evaluate(store.lib.value, mix).files
    }

    private fun enterLullaby(from: BedState) {
        core.playa.setTracking(false)
        s = s.copy(lullabyEnd = clock() + s.lullabyMs)
        persist()
        g.scope.launch {
            core.ready.first { it }
            if (from != BedState.ALARM) {
                val addr = g.settings.btDeviceAddress
                if (addr != null && !core.bt.connect(addr, 4)) {
                    val name = core.bt.device(addr)?.name ?: addr
                    val onSpeaker = if (g.ui.attached) g.ui.polar("bluetooth", "$name not connected. play on the phone speaker?") else true
                    if (!onSpeaker) {
                        g.log.info("cannot connect, cancelling lullaby!")
                        toNormal("aborted"); return@launch
                    }
                }
            }
            if (s.state != BedState.LULLABY) return@launch
            val files = g.store.read { mixFiles("lullaby", BedtimeMixes.LULLABY_GENRES) }
            if (files.isNotEmpty()) core.playa.newPlaylist(files, "mix: lullaby")
            core.playa.play()
            fade(g.settings.volPlayaLullaby, 4000)
            if (from == BedState.NORMAL) {
                delay(4000)
                core.hints.say("good night")
            }
        }
    }

    fun prolong() {
        if (s.state != BedState.LULLABY) return
        s = s.copy(lullabyEnd = clock() + s.lullabyMs)
        persist()
        g.log.info("lullaby prolonged")
    }

    fun lullabyOver() = s.state == BedState.LULLABY && clock() > s.lullabyEnd

    fun toSleeping() = transition(BedState.SLEEPING)

    private fun enterSleeping(from: BedState) {
        core.playa.setTracking(false)
        if (from != BedState.ALARM) {
            core.playa.setVolume(5)
            core.playa.pauseInternal()
            if (from == BedState.LULLABY) g.scope.launch { core.bt.disable() }
        }
        logSet("AsleepAt", clock())
    }

    /** "play" while sleeping: the user is awake (SPEC §11.4) */
    fun awakeByPlay() {
        val h = hourOfDay()
        transition(if (h in 6..13) BedState.ALARM else BedState.LULLABY)
    }

    fun alarm() {
        if (s.state == BedState.ALARM) return
        if (s.state == BedState.NORMAL && s.alarmAt == 0L) {
            g.log.info("alarm without bedtime, ignored"); return
        }
        transition(BedState.ALARM)
    }

    private fun enterAlarm() {
        core.playa.setTracking(false)
        core.playa.setVolume(10)
        cancelAlarm()
        logSet("AlarmAt", clock())
        g.scope.launch {
            core.ready.first { it }
            val addr = g.settings.btDeviceAddress
            if (addr != null) {
                core.bt.enable()
                core.bt.connect(addr, 5)
            }
            if (s.state != BedState.ALARM) return@launch
            val files = g.store.read { mixFiles("alarm", BedtimeMixes.ALARM_GENRES) }
            if (files.isNotEmpty()) core.playa.newPlaylist(files, "mix: alarm")
            core.playa.setVolume(10)
            core.playa.play()
            fade(100, g.settings.fadeDur * 60_000L)
            // nothing to hear (no songs, files missing): beep instead and end the alarm, so it cannot get stuck
            delay(ALARM_CHECK_MS)
            if (s.state == BedState.ALARM && !core.playa.isPlaying) {
                g.log.warning("alarm: nothing is playing, beeping instead")
                core.hints.alarmFallback()
                toNormal("alarm-failed")
            }
            AlarmReceiver.releaseWakeLock()
        }
    }

    private var snoozeJob: Job? = null

    /** previous during the alarm (SPEC §11.5) */
    fun snooze() {
        if (s.state != BedState.ALARM) return
        g.log.info("snooze")
        snoozeJob?.cancel()
        snoozeJob = g.scope.launch {
            fade(10, 2000)
            delay(2000L + g.settings.snoozeMin * 60_000L)
            if (s.state == BedState.ALARM) fade(100, g.settings.fadeDur * 60_000L)
        }
    }

    fun toNormal(reason: String) = transition(BedState.NORMAL, reason)

    private fun enterNormal(from: BedState, reason: String) {
        core.hints.say(if (from == BedState.LULLABY) "lullaby cancelled" else "good morning")
        cancelAlarm()
        core.playa.setTracking(true)
        val ids = s.queueIds
        val origins = s.queueOrigins
        if (core.playa.isPlaying) core.playa.pauseInternal()
        g.scope.launch {
            core.ready.first { it }
            val lib = g.store.lib.value
            val saved = ids.mapIndexedNotNull { i, id -> lib.byId[id]?.let { Playa.Entry(it, origins.getOrElse(i) { "" }) } }
            if (saved.isNotEmpty()) {
                if (core.playa.isPlaying) core.playa.pauseInternal()
                core.playa.newPlaylistEntries(saved, dontPlay = true)
            }
        }
        val now = clock()
        logSet("AwakeAt", now)
        logSet("EndReason", reason)
        val logId = s.sleepLogId
        s = Saved()
        persist()
        g.scope.launch {
            val addr = g.settings.btDeviceAddress
            if (addr != null) {
                core.bt.enable()
                core.bt.connect(addr, 2)
            }
        }
        fade(100, 4000)
        if (logId == 0L) return
    }

    private fun logSet(col: String, v: Any?) {
        val id = s.sleepLogId
        if (id == 0L) return
        g.scope.launch {
            try {
                g.store.sleepLogSet(id, col, v)
            } catch (_: Exception) {
            }
        }
    }

    /** opening the bedtime screen forces state normal */
    fun forceNormal() {
        if (s.state != BedState.NORMAL) toNormal("manual")
    }

    // ------------------------------------------------------------------ airplane mode (SPEC §11.6)

    fun airplaneChanged(on: Boolean) {
        core.airplane.value = on
        g.log.info("airplane mode " + if (on) "on" else "off")
        if (on && s.state == BedState.NORMAL) {
            if (core.playa.isPlaying) core.playa.pause("airplane mode")
            if (g.ui.foreground) core.flows.openBedtime() else Notifications.showBedtimeQuestion(ctx)
        } else if (!on) {
            Notifications.cancelBedtimeQuestion(ctx)
            if (s.state != BedState.NORMAL) toNormal("airplane-off")
        }
    }

    // ------------------------------------------------------------------ alarm (SPEC §11.5)

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun schedule(at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), alarmIntent())
            g.log.info("alarm at ${java.time.Instant.ofEpochMilli(at)}")
        } catch (e: SecurityException) {
            g.log.warning("cannot schedule the alarm: ${e.message}")
        }
    }

    fun cancelAlarm() {
        ctx.getSystemService(AlarmManager::class.java).cancel(alarmIntent())
    }

    /** after a reboot */
    fun rearm() {
        val js = g.settings.bedtimeJson ?: return
        val saved = try { json.decodeFromString(Saved.serializer(), js) } catch (_: Exception) { return }
        if (saved.alarmAt > clock()) schedule(saved.alarmAt)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        var ALARM_CHECK_MS = 15_000L
    }
}
