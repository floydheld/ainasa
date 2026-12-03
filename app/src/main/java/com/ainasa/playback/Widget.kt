package com.ainasa.playback

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews

import com.ainasa.R
import com.ainasa.graph
import com.ainasa.domain.BedState
import com.ainasa.domain.Fmt
import com.ainasa.ui.Palette
import com.ainasa.ui.paletteOf
import android.content.res.ColorStateList
import androidx.compose.ui.graphics.toArgb

/** SPEC §13.3 home-screen widget */
class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) {
        // without a running, restored player: "tap to start ainasa"; the player updates it when ready
        val core = c.graph.core.value
        if (core != null && core.ready.value) update(c, core) else showStart(c)
    }

    companion object {
        /** the widget's colours: the widget preset of the colour settings (SPEC §14.1a) */
        fun palette(ctx: Context): Palette = paletteOf(ctx.graph.settings.widgetPreset)

        /** the notification's colours: its own preset (SPEC §14.1a) */
        fun notificationPalette(ctx: Context): Palette = paletteOf(ctx.graph.settings.notificationPreset)

        fun update(ctx: Context, core: PlayerCore) {
            if (!core.ready.value) return showStart(ctx)
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, Widget::class.java))
            if (ids.isEmpty()) return
            val views = RemoteViews(mapOf(SizeF(180f, 50f) to views(ctx, core, false), SizeF(180f, 150f) to views(ctx, core, true)))
            mgr.updateAppWidget(ids, views)
        }

        /** SPEC §13.3: the player is not running: big logo and "tap to start ainasa", which opens the app */
        fun showStart(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, Widget::class.java))
            if (ids.isEmpty()) return
            val p = palette(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_start)
            v.setColorStateList(R.id.root, "setBackgroundTintList", ColorStateList.valueOf(p.current.toArgb()))
            v.setTextColor(R.id.tvStart, p.text.toArgb())
            v.setOnClickPendingIntent(R.id.root, Notifications.mainIntent(ctx))
            mgr.updateAppWidget(ids, v)
        }

        /**
         * the widget's content; also the playback notification (SPEC §13.2), which uses the
         * layouts' notification twins (no background, no logo, 14 sp text)
         */
        fun views(ctx: Context, core: PlayerCore, big: Boolean, inNotification: Boolean = false): RemoteViews {
            val layout = when {
                inNotification -> if (big) R.layout.notif_large else R.layout.notif_small
                big -> R.layout.widget_large
                else -> R.layout.widget_small
            }
            val v = RemoteViews(ctx.packageName, layout)
            val pal = if (inNotification) notificationPalette(ctx) else palette(ctx)
            colorize(v, pal, big, inNotification)
            val m = core.playa.queue.value.currentEntry?.file
            val now = System.currentTimeMillis()
            if (m == null) {
                v.setTextViewText(R.id.tvGenre, "")
                v.setTextViewText(R.id.tvArtist, "no song")
                v.setTextViewText(R.id.tvTrackTitle, "")
                if (big) {
                    for (id in listOf(R.id.tvYearAlbum, R.id.tvDuration, R.id.tvLd, R.id.tvPd, R.id.tvPc)) v.setTextViewText(id, "")
                }
            } else {
                v.setTextViewText(R.id.tvGenre, Fmt.genreMain(m))
                v.setTextViewText(R.id.tvArtist, m.artist)
                v.setTextViewText(R.id.tvTrackTitle, Fmt.trackTitle(m))
                // folder colour, adjusted for a dark background like the app's dark mode (SPEC §14.1)
                v.setTextColor(R.id.tvTrackTitle, pal.folder(m.color).toArgb())
                if (big) {
                    val p = m.playInfo
                    v.setTextViewText(R.id.tvYearAlbum, Fmt.yearAlbum(m))
                    v.setTextViewText(R.id.tvDuration, Fmt.durationStr(m.duration))
                    if (p.playCount == 0) {
                        v.setTextViewText(R.id.tvLd, "never played")
                        v.setTextViewText(R.id.tvPd, "")
                        v.setTextViewText(R.id.tvPc, "")
                    } else {
                        v.setTextViewText(R.id.tvLd, "l'd " + Fmt.rel(p.loadDate, now))
                        v.setTextViewText(R.id.tvPd, "p'd " + Fmt.rel(p.playDate, now))
                        v.setTextViewText(R.id.tvPc, "${p.playCount}x  ${p.esteem}%")
                    }
                }
            }
            val state = core.bedState.value
            v.setViewVisibility(R.id.imageTracka, if (core.trackingOn.value) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.imageBedtime, if (state == BedState.LULLABY || state == BedState.SLEEPING) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.imageWaketime, if (state == BedState.ALARM) View.VISIBLE else View.GONE)
            v.setImageViewResource(R.id.bttnPlayPause, if (core.playa.isPlaying) R.drawable.pause else R.drawable.play)
            v.setOnClickPendingIntent(R.id.bttnPlayPause, PlaybackService.servicePending(ctx, PlaybackService.ACTION_PLAY_PAUSE))
            v.setOnClickPendingIntent(R.id.bttnNext, PlaybackService.servicePending(ctx, PlaybackService.ACTION_NEXT))
            if (big) v.setOnClickPendingIntent(R.id.bttnPrev, PlaybackService.servicePending(ctx, PlaybackService.ACTION_PREV))
            v.setOnClickPendingIntent(R.id.texts, Notifications.mainIntent(ctx))
            return v
        }

        /** the preset's colours on the views of [big]/[inNotification]'s layout (only ids it has) */
        private fun colorize(v: RemoteViews, p: Palette, big: Boolean, inNotification: Boolean) {
            val text = p.text.toArgb()
            val tint = ColorStateList.valueOf(text)
            val texts = mutableListOf(R.id.tvGenre, R.id.tvArtist, R.id.tvTrackTitle)
            val icons = mutableListOf(R.id.imageWaketime, R.id.imageBedtime, R.id.imageTracka, R.id.bttnPlayPause, R.id.bttnNext)
            if (big) {
                texts += listOf(R.id.tvYearAlbum, R.id.tvDuration, R.id.tvLd, R.id.tvPd, R.id.tvPc)
                icons += R.id.bttnPrev
            }
            if (!inNotification) {
                v.setColorStateList(R.id.root, "setBackgroundTintList", ColorStateList.valueOf(p.current.toArgb()))
            }
            for (id in texts) v.setTextColor(id, text)
            for (id in icons) v.setColorStateList(id, "setImageTintList", tint)
        }
    }
}
