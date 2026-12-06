package com.ainasa.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

import com.ainasa.BuildConfig
import com.ainasa.data.Settings
import com.ainasa.domain.BedState
import com.ainasa.domain.Fmt
import com.ainasa.domain.Leave
import com.ainasa.domain.Lib
import com.ainasa.domain.Mp3
import com.ainasa.domain.Tracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** SPEC §7 (enasa: Playa). Main thread only. */
class Playa(private val core: PlayerCore) {
    private val g get() = core.g
    private val ctx get() = core.ctx
    data class Entry(val file: Mp3, val origin: String) {
        val id get() = file.id
    }

    data class QueueState(val entries: List<Entry>, val current: Int) {
        val currentEntry get() = entries.getOrNull(current)
        val left get() = if (current < 0) entries.size else entries.size - current - 1
        val next get() = entries.getOrNull(current + 1)
    }

    /** playing + position (s) at [at] (elapsedRealtime); consumers extrapolate while playing */
    data class PlayState(val playing: Boolean, val position: Double, val at: Long) {
        fun positionNow(): Double = if (playing) position + (SystemClock.elapsedRealtime() - at) / 1000.0 else position
    }

    private val _queue = MutableStateFlow(QueueState(emptyList(), -1))
    val queue: StateFlow<QueueState> = _queue
    private val _playState = MutableStateFlow(PlayState(false, 0.0, SystemClock.elapsedRealtime()))
    val playState: StateFlow<PlayState> = _playState

    private val entries = ArrayList<Entry>()
    private var current = -1
    var loop = false

    val exo: ExoPlayer = ExoPlayer.Builder(ctx)
        .setHandleAudioBecomingNoisy(false)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build().also {
            it.setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                false,
            )
        }

    private val am = ctx.getSystemService(AudioManager::class.java)
    private var preparedId = 0L
    private var preparedPath = ""
    private var durationChecked = false
    private val tracker: Tracker get() = core.tracker
    private val bed get() = core.bedState.value

    init {
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onTrackEnd()
                if (state == Player.STATE_READY) checkDuration()
                publish()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                publish()
                if (isPlaying) startTicker() else ticker?.cancel()
                core.bt.onPlaybackChanged(isPlaying)
            }

            override fun onPlayerError(error: PlaybackException) {
                val e = entries.getOrNull(current)
                g.log.warning("cannot play ${e?.file?.let { Fmt.fullPathShort(it) } ?: "?"}: ${error.message}")
                preparedId = 0
                if (current + 1 < entries.size) g.main.postDelayed({ advance(current + 1, Leave.NEUTRAL) }, 500)
            }
        })
    }

    // ------------------------------------------------------------------ volume (SPEC §7.4)

    var volume = 100
        private set

    fun setVolume(v: Int) {
        volume = v.coerceIn(5, 100)
        exo.volume = gain(volume)
    }

    // ------------------------------------------------------------------ state

    val isPlaying get() = exo.isPlaying || (exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING)
    val currentFile: Mp3? get() = entries.getOrNull(current)?.file
    val position: Double get() = if (preparedId != 0L) exo.currentPosition / 1000.0 else storedPos

    /** position kept while the player has released the file */
    private var storedPos = 0.0

    private fun publish() {
        _playState.value = PlayState(isPlaying, position, SystemClock.elapsedRealtime())
    }

    private fun publishQueue() {
        _queue.value = QueueState(entries.toList(), current)
        saveSoon()
    }

    // ------------------------------------------------------------------ tracker plumbing

    private var lastPos: Double? = null
    private var ticker: Job? = null
    private var lastSave = 0L

    private fun startTicker() {
        ticker?.cancel()
        lastPos = position
        ticker = g.scope.launch {
            while (isActive) {
                delay(500)
                flushHeard()
                val now = SystemClock.elapsedRealtime()
                if (now - lastSave > 10_000) {
                    lastSave = now
                    g.settings.set(Settings.K.TrackPosition, (position * 1000).toLong())
                }
            }
        }
    }

    private fun flushHeard() {
        if (preparedId == 0L) return
        val p = exo.currentPosition / 1000.0
        val l = lastPos
        if (l != null && p >= l && p - l < 3) tracker.heard(l, p)
        lastPos = p
    }

    private fun leaveCurrent(how: Leave) {
        flushHeard()
        tracker.leave(how)
        lastPos = null
    }

    // ------------------------------------------------------------------ preparing

    private fun prepare(e: Entry, positionSec: Double) {
        val f = File(e.file.fullPath)
        val md = MediaMetadata.Builder()
            .setArtist(e.file.artist).setTitle(e.file.title).setAlbumTitle(e.file.album)
            .setTrackNumber(e.file.track.takeIf { it != 0 }).setRecordingYear(e.file.year.takeIf { it != 0 })
            .setGenre(Fmt.genresJoined(e.file.genres)).setDurationMs((e.file.duration * 1000).toLong())
            .build()
        exo.setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(f)).setMediaId(e.id.toString()).setMediaMetadata(md).build(), (positionSec * 1000).toLong())
        exo.prepare()
        preparedId = e.id
        preparedPath = e.file.fullPath
        durationChecked = false
        storedPos = positionSec
        lastPos = positionSec
    }

    private fun isPrepared(e: Entry) = preparedId == e.id && preparedPath == e.file.fullPath && exo.playbackState != Player.STATE_IDLE

    /** SPEC §7.6 */
    private fun checkDuration() {
        if (durationChecked) return
        val e = entries.getOrNull(current) ?: return
        if (e.id != preparedId) return
        val d = exo.duration
        if (d == C.TIME_UNSET || d <= 0) return
        durationChecked = true
        val real = d / 1000.0
        if (real.roundToInt() != e.file.duration.roundToInt()) {
            g.scope.launch { g.store.updateDuration(e.id, real) }
        }
    }

    // ------------------------------------------------------------------ transport (SPEC §7.3)

    private var focusPaused = false
    private var interruptedAt = 0L
    private var callPaused = false

    /** SPEC §13.8: every transport command with its source */
    private fun logCmd(cmd: String, src: String?) {
        if (src != null) g.log.info("$cmd ($src)")
    }

    fun play(src: String? = null) {
        logCmd("play", src)
        when (bed) {
            BedState.SLEEPING -> {
                core.bedtime.awakeByPlay(); return
            }
            BedState.LULLABY -> if (core.bedtime.lullabyOver()) {
                core.bedtime.toSleeping(); return
            }
            else -> {}
        }
        val e = entries.getOrNull(current)
        if (e == null) {
            core.hints.say("nothing to play"); return
        }
        if (bed == BedState.NORMAL) setVolume(100)
        if (isBlocked(e)) return
        if (!isPrepared(e)) prepare(e, if (preparedId == e.id) storedPos else 0.0)
        if (current == entries.size - 1) core.hints.say("last one")
        if (!tracker.enabled && bed == BedState.NORMAL) core.hints.infoBeep()
        if (requestFocus()) {
            g.startService()
            exo.play()
            tracker.playing(e.file.songKey(), e.file.duration)
            lastPos = position
            publish()
        }
    }

    fun pause(src: String? = null) {
        logCmd("pause", src)
        when (bed) {
            BedState.LULLABY -> {
                core.bedtime.toSleeping(); return
            }
            BedState.ALARM -> {
                core.bedtime.toNormal("alarm"); return
            }
            else -> {}
        }
        focusPaused = false
        callPaused = false
        pauseInternal()
        abandonFocus()
    }

    /** pause without bedtime semantics */
    fun pauseInternal() {
        flushHeard()
        if (exo.playWhenReady) exo.pause()
        tracker.pause()
        storedPos = position
        g.settings.set(Settings.K.TrackPosition, (position * 1000).toLong())
        publish()
        saveSoon()
    }

    /** during the alarm the button always dismisses it, also when nothing could be played */
    fun playPause(src: String? = null) = if (isPlaying || bed == BedState.ALARM) pause(src) else play(src)

    /** only if no other app is playing music */
    fun playIfIdle(src: String? = null) {
        if (!isPlaying && !am.isMusicActive) play(src)
    }

    /** release the file; shown like a pause at the same position */
    fun stop() {
        pauseInternal()
        storedPos = position
        exo.stop()
        abandonFocus()
        publish()
    }

    /** [userSkipped]: the user asked for it (lullaby is prolonged); [how] tells the tracker how the song is left */
    fun next(userSkipped: Boolean = true, how: Leave? = null, src: String? = null) {
        logCmd("next", src)
        if (userSkipped && bed == BedState.LULLABY) core.bedtime.prolong()
        val cls = how ?: if (isPlaying) Leave.SKIP else Leave.NEUTRAL
        if (current + 1 >= entries.size) {
            core.hints.say("the end")
            if (cls == Leave.END) {
                leaveCurrent(Leave.END)
                exo.pause(); exo.seekTo(0); storedPos = 0.0
                abandonFocus()
                publish()
            } else pause0()
            return
        }
        advance(current + 1, cls)
    }

    private fun pause0() {
        pauseInternal()
        abandonFocus()
    }

    fun prev(src: String? = null) {
        logCmd("previous", src)
        if (bed == BedState.LULLABY) core.bedtime.prolong()
        if (bed == BedState.ALARM) {
            core.bedtime.snooze(); return
        }
        if (current <= 0) {
            core.hints.say("the beginning")
            pause0()
            return
        }
        advance(current - 1, Leave.NEUTRAL)
    }

    fun seek(seconds: Double, src: String? = null) {
        logCmd("seek to ${Fmt.durationStr(seconds)}", src)
        if (preparedId == 0L) {
            val e = entries.getOrNull(current) ?: return
            prepare(e, seconds)
        }
        flushHeard()
        exo.seekTo((seconds * 1000).toLong())
        storedPos = seconds
        tracker.seeked(seconds)
        lastPos = seconds
        publish()
    }

    /** makes entry [index] current and plays it from the start */
    fun play(index: Int, src: String? = null) {
        if (index !in entries.indices) return
        logCmd("play entry ${index + 1}", src)
        advance(index, Leave.NEUTRAL)
    }

    private fun advance(index: Int, how: Leave) {
        leaveCurrent(how)
        current = index
        trimHistory()
        val e = entries.getOrNull(current)
        publishQueue()
        if (e == null) return
        prepare(e, 0.0)
        play()
    }

    private fun onTrackEnd() {
        val e = entries.getOrNull(current) ?: return
        val l = lastPos
        if (l != null) tracker.heard(l, e.file.duration.coerceAtLeast(l))
        if (loop) {
            leaveCurrent(Leave.END)
            prepare(e, 0.0)
            play()
            return
        }
        next(userSkipped = false, how = Leave.END)
    }

    // ------------------------------------------------------------------ queue (SPEC §7.2)

    private fun trimHistory() {
        val drop = current - MAX_HISTORY
        if (drop > 0) {
            repeat(drop) { entries.removeAt(0) }
            current -= drop
        }
    }

    fun newPlaylist(files: List<Mp3>, origin: String, dontPlay: Boolean = false) =
        newPlaylistEntries(files.map { Entry(it, origin) }, dontPlay)

    fun newPlaylistEntries(new: List<Entry>, dontPlay: Boolean = false) {
        if (new.isEmpty()) return
        val wasEmpty = current < 0 || entries.isEmpty()
        if (!wasEmpty) while (entries.size > current + 1) entries.removeAt(entries.size - 1)
        else {
            entries.clear(); current = -1
        }
        entries.addAll(new)
        when {
            wasEmpty -> {
                current = 0
                publishQueue()
                if (!dontPlay) {
                    prepare(entries[0], 0.0); play()
                }
            }
            isPlaying -> {
                trimHistory(); publishQueue()
            }
            !dontPlay -> advance(current + 1, Leave.NEUTRAL)
            else -> {
                trimHistory(); publishQueue()
            }
        }
    }

    fun insertAfterCurrent(files: List<Mp3>, origin: String) {
        if (files.isEmpty()) return
        if (entries.isEmpty() || current < 0) {
            append(files, origin); return
        }
        entries.addAll(current + 1, files.map { Entry(it, origin) })
        if (!isPlaying) advance(current + 1, Leave.NEUTRAL) else {
            trimHistory(); publishQueue()
        }
    }

    fun append(files: List<Mp3>, origin: String) {
        if (files.isEmpty()) return
        val wasEmpty = entries.isEmpty()
        entries.addAll(files.map { Entry(it, origin) })
        if (wasEmpty) {
            current = 0
            publishQueue()
            prepare(entries[0], 0.0)
            play()
        } else {
            trimHistory(); publishQueue()
        }
    }

    fun removeIndices(indices: Collection<Int>) {
        val set = indices.filter { it in entries.indices }.toSortedSet()
        if (set.isEmpty()) return
        val removeCurrent = current in set
        if (removeCurrent) {
            leaveCurrent(Leave.NEUTRAL)
            exo.stop(); exo.clearMediaItems()
            preparedId = 0
            storedPos = 0.0
            abandonFocus()
        }
        val old = current
        val following = (old + 1 until entries.size).firstOrNull { it !in set }
        val preceding = (old - 1 downTo 0).firstOrNull { it !in set }
        val keepIdx = if (removeCurrent) following ?: preceding else old
        val newEntries = ArrayList<Entry>()
        var newCurrent = -1
        for ((i, e) in entries.withIndex()) {
            if (i in set) continue
            if (i == keepIdx) newCurrent = newEntries.size
            newEntries.add(e)
        }
        entries.clear(); entries.addAll(newEntries)
        current = newCurrent
        publishQueue()
        publish()
    }

    fun remove(fileId: Long) = removeIndices(entries.indices.filter { entries[it].id == fileId })

    /** re-inserts an entry (undo of a swipe) */
    fun insertAt(index: Int, e: Entry) {
        val i = index.coerceIn(0, entries.size)
        entries.add(i, e)
        if (current < 0) current = 0 else if (i <= current) current++
        publishQueue()
    }

    fun clearPlaylist() {
        leaveCurrent(Leave.NEUTRAL)
        exo.stop(); exo.clearMediaItems()
        preparedId = 0
        storedPos = 0.0
        abandonFocus()
        entries.clear(); current = -1
        publishQueue(); publish()
    }

    /** current entry … end, with origins (bedtime) */
    fun remainingPlaylist(): List<Entry> = if (current < 0) emptyList() else entries.subList(current, entries.size).toList()

    /** the library changed: entries get their new data; deleted files leave the queue */
    fun libChanged(lib: Lib) {
        if (!core.ready.value || entries.isEmpty()) return
        var changed = false
        val gone = ArrayList<Int>()
        for (i in entries.indices) {
            val e = entries[i]
            val n = lib.byId[e.id]
            if (n == null) gone.add(i) else if (n != e.file) {
                entries[i] = e.copy(file = n); changed = true
            }
        }
        if (gone.isNotEmpty()) removeIndices(gone) else if (changed) publishQueue()
        // the current file was moved while the player had it: load it again at the same position
        val e = entries.getOrNull(current) ?: return
        if (preparedId == e.id && preparedPath != e.file.fullPath && blockCount == 0) {
            val wasPlaying = isPlaying
            val pos = position
            prepare(e, pos)
            if (wasPlaying) play()
        }
    }

    // ------------------------------------------------------------------ file-operation lock (SPEC §9.1)

    private var blockCount = 0
    private var blockAll = false
    private val blocked = HashSet<String>()
    private var blockWasPlaying = false
    private var blockPos = 0.0
    private var blockReleased = false

    fun beginBlock(paths: Collection<String>?) {
        if (blockCount == 0) {
            blockAll = false; blocked.clear(); blockReleased = false
            blockWasPlaying = isPlaying
        }
        blockCount++
        if (paths == null) blockAll = true else blocked.addAll(paths)
        val e = entries.getOrNull(current) ?: return
        if (!blockReleased && (blockAll || e.file.fullPath in blocked) && preparedId != 0L) {
            blockPos = (position - 0.25).coerceAtLeast(0.0)
            flushHeard()
            if (exo.playWhenReady) {
                exo.pause(); tracker.pause()
            }
            exo.stop(); exo.clearMediaItems()
            preparedId = 0
            storedPos = blockPos
            blockReleased = true
            publish()
        }
    }

    fun endBlock(fromTrackStart: Boolean = false) {
        if (blockCount == 0) return
        blockCount--
        if (blockCount > 0) return
        val released = blockReleased
        blockReleased = false
        blockAll = false; blocked.clear()
        val e = entries.getOrNull(current) ?: return
        if (released && g.rejectedFolder?.id == e.file.folder?.id && e.file.folder != null) {
            next(userSkipped = false, how = Leave.NEUTRAL); return
        }
        if (released) {
            prepare(e, if (fromTrackStart) 0.0 else blockPos)
            if (blockWasPlaying) play() else publish()
        }
    }

    private fun isBlocked(e: Entry) = blockCount > 0 && (blockAll || e.file.fullPath in blocked)

    // ------------------------------------------------------------------ audio focus, noisy, calls (SPEC §7.5)

    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var hasFocus = false
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attrs).setAcceptsDelayedFocusGain(true)
        .setOnAudioFocusChangeListener({ onFocus(it) }, g.main).build()

    private fun requestFocus(): Boolean {
        if (hasFocus) return true
        return when (am.requestAudioFocus(focusRequest)) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                hasFocus = true; true
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                focusPaused = true; false
            }
            else -> false
        }
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        hasFocus = false
        am.abandonAudioFocusRequest(focusRequest)
    }

    private fun onFocus(change: Int) {
        if (bed != BedState.NORMAL) return
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (change == AudioManager.AUDIOFOCUS_LOSS) hasFocus = false
                if (isPlaying) {
                    g.log.info("playback interrupted (audio focus)")
                    focusPaused = true
                    interruptedAt = System.currentTimeMillis()
                    pauseInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> setVolume(25)
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                setVolume(100)
                if (focusPaused) {
                    focusPaused = false
                    play()
                }
            }
        }
    }

    fun onNoisy() {
        if (bed != BedState.NORMAL || !isPlaying) return
        g.log.info("playback interrupted (audio becoming noisy)")
        interruptedAt = System.currentTimeMillis()
        focusPaused = false
        pauseInternal()
    }

    fun onCall(active: Boolean) {
        if (bed != BedState.NORMAL) return
        if (active) {
            if (isPlaying) {
                pauseInternal(); callPaused = true
            } else if (System.currentTimeMillis() - interruptedAt < 3000) callPaused = true
            if (callPaused) focusPaused = false
            g.log.info("phone call" + if (callPaused) ", paused" else "")
        } else if (callPaused) {
            callPaused = false
            g.main.postDelayed({ play() }, 2000)
        }
    }

    // ------------------------------------------------------------------ tracking toggle

    fun setTracking(on: Boolean) {
        flushHeard()
        tracker.setEnabled(on)
        core.trackingOn.value = on
        val e = entries.getOrNull(current)
        if (on && e != null && isPlaying) tracker.playing(e.file.songKey(), e.file.duration)
        saveSoon()
    }

    // ------------------------------------------------------------------ persistence (SPEC §6.3)

    @Serializable
    data class Saved(val ids: List<Long>, val origins: List<String>, val current: Int, val tracker: Tracker.Saved? = null)

    private var saveJob: Job? = null

    /** off while a full restore puts another queue in place (SPEC §15.0) */
    var persist = true

    fun saveSoon() {
        if (!core.ready.value) return
        saveJob?.cancel()
        saveJob = g.scope.launch {
            delay(300)
            save()
        }
    }

    fun save() {
        if (!persist) return
        val s = Saved(entries.map { it.id }, entries.map { it.origin }, current, tracker.save())
        g.settings.set(Settings.K.Queue, json.encodeToString(Saved.serializer(), s))
    }

    fun restore() {
        val js = g.settings.queueJson
        if (js != null) try {
            val s = json.decodeFromString(Saved.serializer(), js)
            val lib = g.store.lib.value
            entries.clear()
            var cur = -1
            for ((i, id) in s.ids.withIndex()) {
                val f = lib.byId[id] ?: continue
                if (i <= s.current) cur = entries.size
                entries.add(Entry(f, s.origins.getOrElse(i) { "" }))
            }
            current = if (entries.isEmpty()) -1 else cur.coerceAtLeast(0)
            s.tracker?.let { tracker.restore(it) }
            core.trackingOn.value = tracker.enabled
            val e = entries.getOrNull(current)
            if (e != null) {
                val pos = g.settings.trackPosition / 1000.0
                prepare(e, if (s.ids.getOrNull(s.current) == e.id) pos else 0.0)
            }
        } catch (ex: Exception) {
            g.log.warning("restoring the queue failed: ${ex.message}")
        } else core.trackingOn.value = tracker.enabled
        if (BuildConfig.DEBUG && js == null) core.trackingOn.value = tracker.enabled
        _queue.value = QueueState(entries.toList(), current)
        publish()
    }

    fun release() {
        save()
        exo.release()
    }

    companion object {
        const val MAX_HISTORY = 22
        private val json = Json { ignoreUnknownKeys = true }

        /** perceptual curve: gain = 10 ^ log4(volume/100) */
        fun gain(volume: Int): Float = 10.0.pow(ln(volume / 100.0) / ln(4.0)).toFloat()

    }
}
