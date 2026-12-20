package com.industrial.simulator.cabinet

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Mechanical sound effects synthesised in code (no sound files, no microphone). Each effect is a short PCM buffer. */
enum class CabSfx { SWITCH, MCB, CONTACTOR, BUTTON, DOOR_OPEN, DOOR_CLOSE, RELAY, CHIME, LOCK_OPEN, LOCK_CLOSE }

object CabSound {
    private const val RATE = 22050
    private val cache = HashMap<CabSfx, ShortArray>()
    private var track: AudioTrack? = null
    var enabled = true

    private fun make(fx: CabSfx): ShortArray {
        val rnd = Random(fx.ordinal + 7)
        fun buf(sec: Float) = FloatArray((sec * RATE).toInt())
        // decaying burst: noise and a resonant tone starting at t0
        fun hit(b: FloatArray, t0: Float, freq: Float, decay: Float, noise: Float, amp: Float) {
            val s = (t0 * RATE).toInt()
            for (n in s until b.size) {
                val t = (n - s) / RATE.toFloat()
                val env = exp(-t * decay)
                if (env < 0.002f) break
                b[n] += amp * env * ((1 - noise) * sin(2 * PI * freq * t).toFloat() + noise * (rnd.nextFloat() * 2 - 1))
            }
        }
        val b = when (fx) {
            CabSfx.SWITCH -> buf(0.12f).also { hit(it, 0f, 2400f, 90f, 0.5f, 0.8f); hit(it, 0.035f, 900f, 60f, 0.3f, 0.5f) }
            CabSfx.MCB -> buf(0.2f).also { hit(it, 0f, 1500f, 60f, 0.6f, 0.9f); hit(it, 0.05f, 400f, 45f, 0.2f, 0.7f) }
            CabSfx.CONTACTOR -> buf(0.25f).also { hit(it, 0f, 180f, 35f, 0.4f, 1f); hit(it, 0f, 3000f, 120f, 0.8f, 0.6f); hit(it, 0.06f, 1200f, 70f, 0.7f, 0.4f) }
            CabSfx.BUTTON -> buf(0.08f).also { hit(it, 0f, 1800f, 130f, 0.6f, 0.7f) }
            CabSfx.RELAY -> buf(0.1f).also { hit(it, 0f, 2800f, 140f, 0.7f, 0.6f); hit(it, 0.03f, 1400f, 100f, 0.5f, 0.4f) }
            CabSfx.CHIME -> buf(1.9f).also {
                // two-note door chime: "ding" then a lower "dong", each a bell-like decaying tone
                fun note(t0: Float, f: Float) {
                    val s = (t0 * RATE).toInt()
                    for (n in s until it.size) {
                        val t = (n - s) / RATE.toFloat()
                        val env = exp(-t * 2.6f)
                        if (env < 0.002f) break
                        it[n] += 0.8f * env * (sin(2 * PI * f * t).toFloat() + 0.4f * sin(2 * PI * 2 * f * t).toFloat() + 0.15f * sin(2 * PI * 3.01 * f * t).toFloat())
                    }
                }
                note(0f, 659f); note(0.62f, 523f)
                hit(it, 0f, 3000f, 160f, 0.6f, 0.25f); hit(it, 0.62f, 3000f, 160f, 0.6f, 0.25f)
            }
            CabSfx.LOCK_OPEN -> buf(0.5f).also {
                // the lock's electromagnet buzzes, the bolt is pulled back with a clack, and it stops with a click
                val end = (0.26f * RATE).toInt()
                for (n in 0 until end) {
                    val t = n / RATE.toFloat()
                    val sq = if (sin(2 * PI * 100 * t) > 0.0) 1f else -1f
                    it[n] += 0.22f * sq * (0.6f + 0.4f * rnd.nextFloat()) * minOf(1f, (0.26f - t) / 0.03f)
                }
                hit(it, 0.012f, 1600f, 70f, 0.5f, 1f); hit(it, 0.03f, 420f, 40f, 0.2f, 0.8f); hit(it, 0.27f, 2300f, 150f, 0.7f, 0.5f)
            }
            CabSfx.LOCK_CLOSE -> buf(0.25f).also {
                // the spring pushes the bolt out: a sharp metallic clack
                hit(it, 0f, 2000f, 160f, 0.7f, 1f); hit(it, 0f, 500f, 50f, 0.3f, 0.8f); hit(it, 0.09f, 1500f, 180f, 0.6f, 0.4f)
            }
            CabSfx.DOOR_OPEN -> buf(0.7f).also {
                // two latch clicks, then a short, soft hinge squeak and the swish of the door moving
                hit(it, 0f, 2400f, 260f, 0.8f, 0.7f); hit(it, 0.015f, 900f, 180f, 0.5f, 0.5f)
                hit(it, 0.11f, 2000f, 240f, 0.8f, 0.55f)
                val s = (0.2f * RATE).toInt()
                for (n in s until (0.5f * RATE).toInt()) {
                    val t = (n - s) / RATE.toFloat()
                    val env = sin(PI * t / 0.3).toFloat()
                    it[n] += 0.10f * env * sin(2 * PI * (1500 + 350 * sin(2 * PI * 9 * t)) * t).toFloat()
                    it[n] += 0.05f * env * (rnd.nextFloat() * 2 - 1)
                }
            }
            CabSfx.DOOR_CLOSE -> buf(0.75f).also {
                // swish, heavy thump of the sheet-metal door, metallic ring, then the latch click
                val s = (0.02f * RATE).toInt()
                for (n in s until (0.26f * RATE).toInt()) {
                    val t = (n - s) / RATE.toFloat()
                    it[n] += 0.14f * (t / 0.24f) * (rnd.nextFloat() * 2 - 1)
                }
                hit(it, 0.26f, 75f, 11f, 0.3f, 1f); hit(it, 0.26f, 210f, 28f, 0.6f, 0.55f)
                hit(it, 0.27f, 3100f, 28f, 0.2f, 0.18f); hit(it, 0.27f, 1750f, 22f, 0.2f, 0.2f)
                hit(it, 0.40f, 2500f, 240f, 0.8f, 0.55f)
            }
        }
        val peak = b.maxOfOrNull { kotlin.math.abs(it) }?.takeIf { it > 0f } ?: 1f
        return ShortArray(b.size) { (b[it] / peak * 0.85f * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort() }
    }

    @Synchronized
    fun play(fx: CabSfx) {
        if (!enabled) return
        try {
            val pcm = cache.getOrPut(fx) { make(fx) }
            track?.release()
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build().also {
                    it.write(pcm, 0, pcm.size); it.play()
                }
        } catch (_: Throwable) { /* sound is optional */ }
    }

    @Synchronized fun release() { try { track?.release() } catch (_: Throwable) {}; track = null }
}
