package com.industrial.simulator.editor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthesized sound effects (no audio files): button click, contactor clack, breaker thunk, fuse pop,
 * motor hum whose pitch follows the motor speed, and a buzzer tone. Only used in the animated view.
 */
object SoundFx {
    private const val SR = 22050
    private val main = Handler(Looper.getMainLooper())

    private fun tone(t: Double, f: Double) = sin(2 * PI * f * t)

    private fun synth(seconds: Double, gen: (Double) -> Double): ShortArray {
        val n = (SR * seconds).toInt()
        return ShortArray(n) { i -> (gen(i / SR.toDouble()).coerceIn(-1.0, 1.0) * 32000).toInt().toShort() }
    }

    private val clickBuf by lazy {
        synth(0.04) { t -> (Random.nextDouble(-1.0, 1.0) * 0.5 + tone(t, 1900.0) * 0.5) * exp(-t / 0.006) * 0.8 }
    }
    private val thunkBuf by lazy {
        synth(0.12) { t -> (tone(t, 110.0) * 0.8 + Random.nextDouble(-1.0, 1.0) * 0.3 * exp(-t / 0.01)) * exp(-t / 0.035) }
    }
    private val clackBuf by lazy {
        synth(0.14) { t ->
            val a = (Random.nextDouble(-1.0, 1.0) * 0.6 + tone(t, 420.0) * 0.5) * exp(-t / 0.008)
            val t2 = t - 0.035
            val b = if (t2 > 0) (Random.nextDouble(-1.0, 1.0) * 0.5 + tone(t2, 900.0) * 0.4) * exp(-t2 / 0.012) else 0.0
            (a + b) * 0.9
        }
    }
    private val popBuf by lazy {
        synth(0.35) { t ->
            val burst = Random.nextDouble(-1.0, 1.0) * exp(-t / 0.045)
            val crackle = if (Random.nextDouble() < 0.02) Random.nextDouble(-1.0, 1.0) * exp(-t / 0.15) else 0.0
            (burst * 0.9 + crackle * 0.7 + tone(t, 140.0) * 0.5 * exp(-t / 0.05))
        }
    }

    private fun play(buf: ShortArray) {
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(buf.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(buf, 0, buf.size)
            track.play()
            main.postDelayed({ runCatching { track.release() } }, buf.size * 1000L / SR + 400)
        } catch (_: Exception) { }
    }

    fun click() = play(clickBuf)
    fun thunk() = play(thunkBuf)
    fun clack() = play(clackBuf)
    fun pop() = play(popBuf)

    // ---- continuous sounds: motor hum + buzzer, mixed by one background thread ----
    @Volatile private var humSpeed = 0f
    @Volatile private var buzzOn = false
    @Volatile private var loop: Thread? = null

    fun setMotor(speed: Float) { humSpeed = speed; ensureLoop() }
    fun setBuzz(on: Boolean) { buzzOn = on; ensureLoop() }
    fun stopLoops() { humSpeed = 0f; buzzOn = false }

    @Synchronized private fun ensureLoop() {
        if (loop != null || (humSpeed < 0.01f && !buzzOn)) return
        val t = Thread { runLoop() }
        loop = t
        t.isDaemon = true
        t.start()
    }

    private fun runLoop() {
        var track: AudioTrack? = null
        try {
            val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(minBuf, 4096))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            val buf = ShortArray(1024)
            var ph = 0.0
            var pb = 0.0
            var idle = 0
            while (true) {
                val sp = humSpeed
                val bz = buzzOn
                if (sp < 0.01f && !bz) { if (++idle > 6) break } else idle = 0
                val f = 35.0 + 140.0 * sp
                val amp = 0.2 * min(1.0, sp * 1.4)
                for (i in buf.indices) {
                    ph += 2 * PI * f / SR
                    pb += 2 * PI * 440.0 / SR
                    var v = 0.0
                    if (sp >= 0.01f) v += amp * (sin(ph) + 0.5 * sin(2 * ph) + 0.25 * sin(3 * ph) + 0.12 * Random.nextDouble(-1.0, 1.0))
                    if (bz) v += 0.12 * (if (sin(pb) > 0) 1.0 else -1.0)
                    buf[i] = (v.coerceIn(-1.0, 1.0) * 32000).toInt().toShort()
                }
                track.write(buf, 0, buf.size)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { track?.stop(); track?.release() }
            loop = null
        }
    }
}
