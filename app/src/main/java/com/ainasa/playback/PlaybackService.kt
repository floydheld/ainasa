package com.ainasa.playback

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.provider.Settings
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures

import com.ainasa.R
import com.ainasa.graph
import com.ainasa.domain.Fmt
import com.ainasa.domain.Leave
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.launch

/**
 * SPEC §13.1 (enasa: Preserva): the player. Owns the [PlayerCore] and the media session and stays
 * a foreground service with its notification for as long as the process lives, also while paused,
 * so that Bluetooth auto-play, the airplane trigger, calls, volume gestures and the alarm keep
 * working. Started by the app, the widget, media buttons, the alarm and at boot; never stopped by
 * ainasa. No spoken greeting (removed 2026-11-18).
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var core: PlayerCore
    private val g get() = core.g
    private var session: MediaSession? = null
    private val jobs = ArrayList<Job>()
    private var telephonyCallback: TelephonyCallback? = null

    /** every controller (headset, lock screen, AVRCP, Auto, assistants) goes through Playa's commands (SPEC §7.3) */
    private inner class SessionPlayer(p: Player) : ForwardingPlayer(p) {
        private val extra = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_STOP,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA,
            Player.COMMAND_GET_TIMELINE,
        ).build()

        /** "media session: <controller package>" so the log shows who sent it (watch, car …); media keys reach us as ourselves */
        private val src: String
            get() = session?.controllerForCurrentRequest?.packageName?.takeIf { it != packageName }?.let { "$SRC: $it" } ?: SRC

        override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon().addAll(extra).build()
        override fun isCommandAvailable(command: Int) = extra.contains(command) || super.isCommandAvailable(command)
        override fun play() = core.playa.play(src)
        override fun pause() = core.playa.pause(src)
        override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) core.playa.play(src) else core.playa.pause(src)
        override fun stop() = core.playa.pause(src)
        override fun prepare() {}
        override fun seekToDefaultPosition() {}
        override fun seekToNext() = core.playa.next(src = src)
        override fun seekToNextMediaItem() = core.playa.next(src = src)
        override fun seekToPrevious() = core.playa.prev(src)
        override fun seekToPreviousMediaItem() = core.playa.prev(src)
        override fun seekTo(positionMs: Long) = core.playa.seek(positionMs / 1000.0, src)
        override fun hasNextMediaItem() = true

        /** SPEC §13.1: an empty queue still shows who is there */
        override fun getMediaMetadata(): MediaMetadata =
            if (core.playa.queue.value.currentEntry == null) EMPTY else super.getMediaMetadata()
        override fun hasPreviousMediaItem() = true
    }

    /**
     * SPEC §13.1: every controller may control the player. Media3 gives controllers it can't verify
     * (it can't even see the Pebble app's package without a <queries> entry) read access only, and
     * silently drops their play/pause/next/previous: the Pebble app showed the song but its buttons
     * did nothing.
     */
    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnectAsync(session: MediaSession, controller: MediaSession.ControllerInfo) =
            Futures.immediateFuture(
                MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                    .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS)
                    .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                    .build(),
            )
    }

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) core.playa.onNoisy()
        }
    }

    private val airplane = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            core.bedtime.airplaneChanged(i.getBooleanExtra("state", false))
        }
    }

    override fun onCreate() {
        super.onCreate()
        core = PlayerCore(this, graph)
        Notifications.createChannels(this)
        updateNotification()
        session = MediaSession.Builder(this, SessionPlayer(core.playa.exo))
            .setSessionActivity(Notifications.mainIntent(this))
            .setCallback(sessionCallback)
            .build()
        val exported = ContextCompat.RECEIVER_EXPORTED
        ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), exported)
        ContextCompat.registerReceiver(this, airplane, IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED), exported)
        ContextCompat.registerReceiver(this, core.sysVolume.receiver, core.sysVolume.filter, exported)
        ContextCompat.registerReceiver(this, core.bt.receiver, core.bt.filter, exported)
        core.airplane.value = Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        core.bt.start()
        registerCalls()
        core.start()
        graph.attach(core)
        jobs += g.scope.launch {
            // colours: the widget and notification presets (SPEC §14.1a); ready: the widget leaves "tap to start"
            val colors = g.settings.prefs.map { g.settings.widgetPreset to g.settings.notificationPreset }.distinctUntilChanged()
            combine(core.playa.queue, core.playa.playState, core.trackingOn, core.bedState, core.output, core.ready, colors) { }
                .collect {
                    updateNotification()
                    Widget.update(this@PlaybackService, core)
                }
        }
        g.log.info("playback service started")
    }

    @SuppressLint("MissingPermission")
    private fun registerCalls() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                g.main.post { core.playa.onCall(state != TelephonyManager.CALL_STATE_IDLE) }
            }
        }
        try {
            tm.registerTelephonyCallback(mainExecutor, cb)
            telephonyCallback = cb
        } catch (e: Exception) {
            g.log.info("call state not available: ${e.message}")
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) = updateNotification()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ALARM -> core.bedtime.alarm()
            ACTION_PLAY_PAUSE -> core.playa.playPause(SRC_BUTTONS)
            ACTION_NEXT -> core.playa.next(src = SRC_BUTTONS)
            ACTION_PREV -> core.playa.prev(SRC_BUTTONS)
            ACTION_TRACKING -> core.playa.setTracking(!core.tracker.enabled)
            ACTION_BOOT -> g.log.info("started after boot")
            ACTION_REPOST -> updateNotification()
            null -> {}
            else -> return super.onStartCommand(intent, flags, startId)
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // stays alive (SPEC §13.1)
        core.playa.save()
    }

    override fun onDestroy() {
        graph.attach(null)
        jobs.forEach { it.cancel() }
        for (r in listOf(noisy, airplane, core.sysVolume.receiver, core.bt.receiver)) try {
            unregisterReceiver(r)
        } catch (_: Exception) {
        }
        telephonyCallback?.let { getSystemService(TelephonyManager::class.java)?.unregisterTelephonyCallback(it) }
        session?.release()
        session = null
        core.release()
        Widget.showStart(this)
        g.log.info("playback service stopped")
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notification (SPEC §13.2)

    private fun buildNotification(): Notification {
        val q = core.playa.queue.value
        val m = q.currentEntry?.file
        val b = NotificationCompat.Builder(this, Notifications.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.enasa_mono_white)
            .setContentTitle(m?.let { Fmt.trackTitle(it) } ?: "playlist empty")
            .setContentText(m?.artist ?: "ainasa")
            .setContentIntent(Notifications.mainIntent(this))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true).setSilent(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            // the user may swipe it away (Android 14+): it comes back at once
            .setDeleteIntent(servicePending(this, ACTION_REPOST))
        // SPEC §13.2: always the widget's layouts and buttons (§13.3) in its own preset's colours; no media
        // notification, so Android shows no stock player (controllers still use the session)
        b.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(Widget.views(this, core, big = false, inNotification = true))
            .setCustomBigContentView(Widget.views(this, core, big = true, inNotification = true))
            .setColorized(true).setColor(Widget.notificationPalette(this).current.toArgb())
        return b.build()
    }

    /**
     * (re)posts the notification as a foreground service. Type "media playback" plus "special use"
     * (always-on player); where media playback may not be started (after boot) special use alone.
     */
    private fun updateNotification() {
        val n = buildNotification()
        val media = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        try {
            startForeground(Notifications.ID_PLAYBACK, n, media)
        } catch (e: Exception) {
            try {
                startForeground(Notifications.ID_PLAYBACK, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } catch (e2: Exception) {
                graph.log.warning("cannot keep the player in the foreground: ${e2.message}")
            }
        }
    }

    companion object {
        /** sources in the log: headset, lock screen, bluetooth, car … all come through the session */
        val EMPTY: MediaMetadata = MediaMetadata.Builder().setArtist("ainasa").setTitle("playlist empty").build()
        const val SRC = "media session"
        const val SRC_BUTTONS = "notification/widget"
        const val ACTION_ALARM = "com.ainasa.action.ALARM"
        const val ACTION_PLAY_PAUSE = "com.ainasa.action.PLAY_PAUSE"
        const val ACTION_NEXT = "com.ainasa.action.NEXT"
        const val ACTION_PREV = "com.ainasa.action.PREV"
        const val ACTION_TRACKING = "com.ainasa.action.TRACKING"
        const val ACTION_BOOT = "com.ainasa.action.BOOT"
        const val ACTION_REPOST = "com.ainasa.action.REPOST"

        fun servicePending(ctx: Context, act: String): PendingIntent = PendingIntent.getForegroundService(
            ctx, act.hashCode(), Intent(ctx, PlaybackService::class.java).setAction(act), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
