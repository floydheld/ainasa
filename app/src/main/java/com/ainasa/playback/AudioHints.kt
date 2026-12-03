package com.ainasa.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.tts.TextToSpeech

import com.ainasa.domain.BedState
import java.util.Locale

/** SPEC §7.8, §13.7: spoken hints and beeps */
class AudioHints(private val core: PlayerCore) {
    private val g get() = core.g
    private val ctx get() = core.ctx
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        try {
            tts = TextToSpeech(ctx) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.UK
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    )
                    ready = true
                } else g.log.info("text to speech is not available")
            }
        } catch (e: Exception) {
            g.log.info("text to speech is not available: ${e.message}")
        }
    }

    fun release() {
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }


    fun say(text: String) {
        g.log.info("say: $text")
        if (!g.settings.audioHints) return
        val t = tts
        if (t == null || !ready) return
        val p = Bundle()
        val vol = maxOf(0.2f, core.playa.volume / 100f)
        p.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol)
        t.playSilentUtterance(250, TextToSpeech.QUEUE_FLUSH, null)
        t.speak(text, TextToSpeech.QUEUE_ADD, p, text)
    }

    private val tone: ToneGenerator? by lazy {
        try { ToneGenerator(AudioManager.STREAM_MUSIC, 100) } catch (_: Exception) { null }
    }

    fun infoBeep() {
        if (!g.settings.audioHints) return
        tone?.startTone(ToneGenerator.TONE_CDMA_PIP, 100)
    }

    fun errorBeep() {
        if (!g.settings.audioHints || core.bedState.value != BedState.NORMAL) return
        tone?.startTone(ToneGenerator.TONE_CDMA_ONE_MIN_BEEP, 300)
    }

    /** the alarm could not start the service: 10 error beeps 2 s apart [2019] */
    fun alarmFallback() {
        for (i in 0 until 10) g.main.postDelayed({ tone?.startTone(ToneGenerator.TONE_CDMA_ONE_MIN_BEEP, 500) }, i * 2000L)
    }
}
