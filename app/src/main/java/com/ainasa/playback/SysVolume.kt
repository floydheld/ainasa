package com.ainasa.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock

import com.ainasa.domain.BedState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** SPEC §11.7 system volume regulation and §13.5 volume-key gestures */
class SysVolume(private val core: PlayerCore) {
    private val g get() = core.g
    private val ctx get() = core.ctx
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val max get() = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private val min get() = am.getStreamMinVolume(AudioManager.STREAM_MUSIC)
    private var ramping: Job? = null
    private var rampUntil = 0L

    val percent: Int get() = (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100.0 / max).roundToInt()

    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getIntExtra(EXTRA_TYPE, -1) != AudioManager.STREAM_MUSIC) return
            val v = i.getIntExtra(EXTRA_VALUE, -1)
            val prev = i.getIntExtra(EXTRA_PREV, -1)
            if (v < 0 || prev < 0 || v == prev) return
            changed(prev, v)
        }
    }
    val filter = IntentFilter(ACTION)

    private fun changed(prev: Int, v: Int) {
        val now = SystemClock.elapsedRealtime()
        if (ramping?.isActive == true || now < rampUntil) return
        val state = core.bedState.value
        if (state == BedState.LULLABY) core.bedtime.prolong()
        if (g.settings.volumeKeyGestures) gesture(if (v > prev) 1 else -1, now)
        if (v == 0 && core.playa.isPlaying) core.playa.pause("volume 0")
    }

    // ------------------------------------------------------------------ gestures

    private var lastDir = 0
    private var lastTime = 0L
    private var pendingDir = 0
    private var pendingTime = 0L

    private fun gesture(dir: Int, t: Long) {
        if (lastDir == dir && t - lastTime <= 500) {
            // held or pressed repeatedly: no gesture
            pendingDir = 0
        } else if (pendingDir != 0 && pendingDir != dir && t - pendingTime <= 1500) {
            if (pendingDir > 0) {
                core.playa.playPause("volume gesture")
            } else {
                core.playa.next(src = "volume gesture")
            }
            pendingDir = 0
        } else {
            pendingDir = dir; pendingTime = t
        }
        lastDir = dir; lastTime = t
    }

    // ------------------------------------------------------------------ regulation

    /**
     * SPEC §11.7: in bedtime states the phone volume is set for the state (also again when the
     * Bluetooth output changes); back in normal the volume from before bedtime ([restore]) returns.
     * Per-output volumes are Android's job.
     */
    fun recall(restore: Int? = null) {
        val s = g.settings
        if (!s.bedtimePhoneVolume) return
        val target = when (core.bedState.value) {
            BedState.LULLABY -> s.volSysLullaby
            BedState.ALARM -> s.volSysAlarm
            BedState.SLEEPING -> 10
            BedState.NORMAL -> restore ?: return
        }
        rampTo(target)
    }

    fun rampTo(percent: Int) {
        ramping?.cancel()
        val target = (percent * max / 100.0).roundToInt().coerceIn(min, max)
        ramping = g.scope.launch {
            var cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            while (cur != target) {
                cur += if (target > cur) 1 else -1
                rampUntil = SystemClock.elapsedRealtime() + 500
                am.setStreamVolume(AudioManager.STREAM_MUSIC, cur, 0)
                delay(100)
            }
            rampUntil = SystemClock.elapsedRealtime() + 500
        }
    }

    companion object {
        const val ACTION = "android.media.VOLUME_CHANGED_ACTION"
        const val EXTRA_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        const val EXTRA_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
        const val EXTRA_PREV = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"
    }
}
