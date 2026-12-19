package com.industrial.simulator.cabinet

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.industrial.simulator.cabinet.teacher.SpeechNormalizer
import com.industrial.simulator.cabinet.teacher.Tone
import com.industrial.simulator.cabinet.teacher.VoiceEngine
import java.util.Locale

/**
 * The phone's own Persian text-to-speech. It is no longer the teacher's only voice: it is the fallback engine
 * of [com.industrial.simulator.cabinet.teacher.TeacherVoice], used when no neural voice pack is usable.
 * Sentences are spoken one by one with natural pauses between them.
 */
class AndroidTtsEngine(context: Context) : VoiceEngine, TextToSpeech.OnInitListener {
    override val id = "system"
    override val label = "صدای سیستم (Android)"
    private val tts = TextToSpeech(context.applicationContext, this)
    @Volatile private var ready = false
    @Volatile private var persian = false
    @Volatile private var pending: ((Boolean) -> Unit)? = null
    @Volatile private var lastId = ""

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val r = tts.setLanguage(Locale("fa", "IR"))
        persian = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId == lastId) finish(true) }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { if (utteranceId == lastId) finish(false) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {}
        })
        ready = true
    }

    private fun finish(ok: Boolean) { val d = pending; pending = null; d?.invoke(ok) }

    override fun isAvailable() = ready && persian

    override fun speak(text: String, tone: Tone, rate: Float, volume: Float, done: (Boolean) -> Unit) {
        if (!isAvailable()) { done(false); return }
        val chunks = SpeechNormalizer.chunks(text)
        if (chunks.isEmpty()) { done(true); return }
        val (r, p) = SpeechNormalizer.prosody(tone, rate, 0, text.trimEnd().endsWith("؟"))
        tts.setSpeechRate(r); tts.setPitch(p)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f)) }
        pending = done
        tts.stop()
        val stamp = System.nanoTime()
        lastId = "t$stamp-${chunks.size - 1}"
        chunks.forEachIndexed { n, c ->
            tts.speak(c.text, if (n == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, params, "t$stamp-$n")
            if (n < chunks.size - 1) tts.playSilence(c.pauseMs, TextToSpeech.QUEUE_ADD, null)
        }
    }

    override fun stop() { pending = null; if (ready) tts.stop() }
    override fun release() { pending = null; tts.stop(); tts.shutdown() }
}
