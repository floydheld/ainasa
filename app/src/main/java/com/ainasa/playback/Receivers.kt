package com.ainasa.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.ainasa.graph

/** the scheduled bedtime alarm (SPEC §11.5): starts the service, which restores bedtime and plays */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pm = c.getSystemService(PowerManager::class.java)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ainasa:alarm").apply { acquire(5 * 60_000L) }
        c.graph.log.info("alarm received")
        try {
            c.startForegroundService(Intent(c, PlaybackService::class.java).setAction(PlaybackService.ACTION_ALARM))
        } catch (e: Exception) {
            c.graph.log.severe("alarm: cannot start the service: ${e.message}")
            beeps()
        }
    }

    companion object {
        const val ACTION = "com.ainasa.ALARM"
        private var wakeLock: PowerManager.WakeLock? = null

        fun releaseWakeLock() {
            Handler(Looper.getMainLooper()).postDelayed({
                wakeLock?.let { if (it.isHeld) it.release() }
                wakeLock = null
            }, 5000)
        }

        /** no player: 10 error beeps 2 s apart [2019] */
        fun beeps() {
            val tone = try { ToneGenerator(AudioManager.STREAM_ALARM, 100) } catch (_: Exception) { return }
            val h = Handler(Looper.getMainLooper())
            for (n in 0 until 10) h.postDelayed({ tone.startTone(ToneGenerator.TONE_CDMA_ONE_MIN_BEEP, 500) }, n * 2000L)
        }
    }
}

/** after a reboot the player starts again, ready and visible (it re-arms a pending alarm itself) */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != "android.intent.action.QUICKBOOT_POWERON") return
        try {
            c.startForegroundService(Intent(c, PlaybackService::class.java).setAction(PlaybackService.ACTION_BOOT))
        } catch (e: Exception) {
            c.graph.log.warning("cannot start the player after boot: ${e.message}")
        }
    }
}
