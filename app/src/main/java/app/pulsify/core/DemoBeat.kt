package app.pulsify.core

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * The Studio's "Demo beat": a real, audible 4-bar groove (112 BPM) synthesised once in code and
 * looped with AudioTrack, so the creatures have music to dance to without the user playing any.
 * Kick, clap, hats, a bass line and soft chord stabs; nothing is recorded or downloaded.
 */
object DemoBeat {
    const val BPM = 112.0
    private const val RATE = 44100
    private const val BARS = 4
    private val beatSamples = (RATE * 60.0 / BPM)
    private val total = (beatSamples * 4 * BARS).toInt()

    @Volatile private var track: AudioTrack? = null
    @Volatile private var pcm: ShortArray? = null
    @Volatile private var wanted = false
    private val lock = Any()

    /** Starts the loop (synthesised on a background thread the first time). */
    fun start() {
        wanted = true
        Thread({
            try {
                val data = pcm ?: synth().also { pcm = it }
                synchronized(lock) {
                    if (!wanted || track != null) return@Thread
                    val bytes = data.size * 2
                    val t = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(bytes)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()
                    t.write(data, 0, data.size)
                    t.setLoopPoints(0, data.size, -1)
                    t.play()
                    track = t
                }
            } catch (t: Throwable) {
                CrashLog.note("demo beat: ${t.message}")
            }
        }, "demo-beat").start()
    }

    fun stop() {
        wanted = false
        synchronized(lock) {
            try { track?.stop(); track?.release() } catch (_: Throwable) { }
            track = null
        }
    }

    /** Beats played so far (fractional), in step with what is heard; null while not playing. */
    fun beatPosition(): Double? {
        val t = track ?: return null
        return try { (t.playbackHeadPosition % total) / beatSamples } catch (_: Throwable) { null }
    }

    private fun synth(): ShortArray {
        val out = FloatArray(total)
        val rnd = Random(7)
        val sixteenth = beatSamples / 4.0
        // chord roots per bar: Am, Am, F, G (bass in octave 1, stabs in octave 3)
        val roots = doubleArrayOf(55.0, 55.0, 43.65, 49.0)
        val thirds = doubleArrayOf(1.1892, 1.1892, 1.2599, 1.2599)
        var lp = 0.0
        for (bar in 0 until BARS) for (step in 0 until 16) {
            val at = ((bar * 16 + step) * sixteenth).toInt()
            // kick: 1, 3, and a pickup on the last 16th of beat 2 every other bar
            if (step == 0 || step == 8 || (step == 7 && bar % 2 == 1) || (step == 10 && bar == 3)) hit(out, at, 0.42) { t ->
                // pitch falls 155 Hz -> 45 Hz: the phase is the integral of that sweep
                val ph = 45.0 * t + 110.0 * (1 - exp(-t * 28.0)) / 28.0
                (sin(2 * PI * ph) * exp(-t * 7.5) + (if (t < 0.004) 0.6 else 0.0)) * 0.95
            }
            // clap on 2 and 4
            if (step == 4 || step == 12) hit(out, at, 0.25) { t ->
                val n = rnd.nextDouble() * 2 - 1
                val env = exp(-t * 18.0) + 0.6 * exp(-((t - 0.012) * 300).let { it * it })
                n * env * 0.45 + sin(2 * PI * 190.0 * t) * exp(-t * 30.0) * 0.2
            }
            // hats on every 8th, open hat before each bar line
            if (step % 2 == 0) hit(out, at, 0.05) { t -> (rnd.nextDouble() * 2 - 1) * exp(-t * 90.0) * (if (step % 4 == 2) 0.22 else 0.12) }
            if (step == 14) hit(out, at, 0.2) { t -> (rnd.nextDouble() * 2 - 1) * exp(-t * 16.0) * 0.12 }
            // bass: 8ths with an octave jump on the off-beats
            if (step % 2 == 0) {
                val f = roots[bar] * (if (step % 4 == 2) 2.0 else 1.0)
                hit(out, at, sixteenth * 1.7 / RATE) { t ->
                    val p = phaseOf(t, f)
                    (sin(2 * PI * p) + 0.5 * sin(4 * PI * p) + 0.25 * sin(6 * PI * p)) * (1 - exp(-t * 400.0)) * exp(-t * 6.0) * 0.32
                }
            }
            // soft chord stab on beat 1 and the "and" of 2
            if (step == 0 || step == 6) {
                val r = roots[bar] * 4.0
                hit(out, at, 0.5) { t ->
                    val env = (1 - exp(-t * 60.0)) * exp(-t * 5.0) * 0.07
                    (tri(t * r) + tri(t * r * thirds[bar]) + tri(t * r * 1.4983)) * env
                }
            }
        }
        // gentle low-pass on the whole mix and a soft clip
        val pcm = ShortArray(total)
        for (i in 0 until total) {
            lp += (out[i] - lp) * 0.55
            pcm[i] = (tanh(lp * 1.2) * 0.85 * Short.MAX_VALUE).toInt().toShort()
        }
        return pcm
    }

    /** Phase of a sweeping oscillator, integrated simply (fine for short drum hits). */
    private fun phaseOf(t: Double, f: Double): Double = f * t
    private fun tri(p: Double): Double { val x = p - kotlin.math.floor(p); return 4 * kotlin.math.abs(x - 0.5) - 1 }

    private inline fun hit(out: FloatArray, at: Int, seconds: Double, gen: (Double) -> Double) {
        val n = (seconds * RATE).toInt()
        for (k in 0 until n) {
            val i = (at + k) % out.size
            out[i] += gen(k.toDouble() / RATE).toFloat()
        }
    }
}
