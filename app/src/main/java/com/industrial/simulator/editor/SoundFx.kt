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
    @Volatile private var bellOn = false
    @Volatile private var loop: Thread? = null

    fun setMotor(speed: Float) { humSpeed = speed; ensureLoop() }
    fun setBuzz(on: Boolean) { buzzOn = on; ensureLoop() }
    /** Electric alarm bell: a hammer hitting the metal dome about 24 times a second. */
    fun setBell(on: Boolean) { bellOn = on; ensureLoop() }
    fun stopLoops() { humSpeed = 0f; buzzOn = false; bellOn = false }

    @Synchronized private fun ensureLoop() {
        if (loop != null || (humSpeed < 0.01f && !buzzOn && !bellOn)) return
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
            var ph = 0.0      // rotor / shaft rumble
            var pe = 0.0      // magnetic hum at twice the 50 Hz mains frequency
            var pw = 0.0      // slot whine, rises with speed
            var pb = 0.0      // buzzer
            var sm = 0.0      // smoothed speed: the sound spins up and coasts down like the picture
            var fan = 0.0     // low-passed noise = air from the fan
            var idle = 0
            val bp = DoubleArray(4)   // partials of the bell dome (inharmonic, like real metal)
            var strike = 0            // samples since the hammer last hit
            var hit = 0               // hit counter: every hit is a little different
            var wasBell = 0.0         // smoothed on/off so the bell does not click
            while (true) {
                val target = humSpeed.toDouble()
                val bz = buzzOn
                val bellTarget = if (bellOn) 1.0 else 0.0
                if (target < 0.01 && sm < 0.01 && !bz && bellTarget == 0.0 && wasBell < 0.003) { if (++idle > 8) break } else idle = 0
                for (i in buf.indices) {
                    sm += (target - sm) * 0.0006
                    ph += 2 * PI * (55.0 + 110.0 * sm) / SR
                    pe += 2 * PI * 100.0 / SR
                    pw += 2 * PI * (420.0 + 1400.0 * sm) / SR
                    pb += 2 * PI * 440.0 / SR
                    fan += (Random.nextDouble(-1.0, 1.0) - fan) * 0.10
                    var v = 0.0
                    wasBell += (bellTarget - wasBell) * 0.004
                    if (wasBell > 0.003) {
                        if (strike == 0) hit++
                        val t = strike / SR.toDouble()
                        val env = exp(-t / 0.045)
                        val lvl = 0.85 + 0.15 * sin(hit * 1.7)
                        val f0 = 1050.0
                        bp[0] += 2 * PI * f0 / SR; bp[1] += 2 * PI * f0 * 2.76 / SR
                        bp[2] += 2 * PI * f0 * 5.40 / SR; bp[3] += 2 * PI * f0 * 8.93 / SR
                        val ring = sin(bp[0]) + 0.65 * sin(bp[1]) + 0.40 * sin(bp[2]) + 0.22 * sin(bp[3])
                        val click = if (strike < 60) Random.nextDouble(-1.0, 1.0) * (1.0 - strike / 60.0) else 0.0
                        v += wasBell * lvl * (0.17 * env * ring + 0.22 * click)
                        if (++strike >= SR / 24) strike = 0
                    }
                    if (sm >= 0.004) {
                        val amp = 0.24 * min(1.0, sm * 1.5)
                        v += amp * (0.55 * sin(ph) + 0.30 * sin(2 * ph) + 0.20 * sin(3 * ph) +
                            0.35 * min(1.0, sm * 3.0) * (sin(pe) + 0.5 * sin(3 * pe)) + 0.10 * sm * sm * sin(pw) + 1.5 * sm * fan)
                    }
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
