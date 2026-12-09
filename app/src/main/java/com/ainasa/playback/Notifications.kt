package com.ainasa.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.ainasa.R
import com.ainasa.ui.MainActivity

object Notifications {
    /**
     * SPEC §13.2: highest importance (but no sound, no vibration, no badge; the notification itself is
     * silent, so it never pops up), so it ranks above every other notification. A channel's importance
     * cannot be raised, hence a new id; the older channels "playback" (low) and "player" (default) are deleted.
     */
    const val CHANNEL_PLAYBACK = "player_top"
    private val CHANNELS_PLAYBACK_OLD = listOf("playback", "player")
    const val CHANNEL_ALERT = "alert"
    const val ID_PLAYBACK = 1001
    const val ID_BT = 1002
    const val ID_BEDTIME = 1003

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        CHANNELS_PLAYBACK_OLD.forEach { nm.deleteNotificationChannel(it) }
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PLAYBACK, "ainasa playback", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Media Playback Controls"
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERT, "ainasa bedtime and bluetooth", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "bedtime question, bluetooth requests"
            },
        )
    }

    fun mainIntent(ctx: Context, extra: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (extra != null) i.putExtra(MainActivity.EXTRA_OPEN, extra)
        return PendingIntent.getActivity(ctx, extra?.hashCode() ?: 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** airplane mode switched on: "bedtime?" with a full-screen intent (SPEC §11.6) */
    fun showBedtimeQuestion(ctx: Context) {
        createChannels(ctx)
        val pi = mainIntent(ctx, MainActivity.OPEN_BEDTIME)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.enasa_mono_white).setContentTitle("bedtime?").setContentText("tap to open the bedtime screen")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(pi).setFullScreenIntent(pi, true).setAutoCancel(true).build()
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(ID_BEDTIME, n)
        } catch (_: Exception) {
        }
    }

    fun cancelBedtimeQuestion(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(ID_BEDTIME)
}
