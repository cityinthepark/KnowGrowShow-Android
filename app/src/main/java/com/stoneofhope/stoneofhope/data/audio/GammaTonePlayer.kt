package com.stoneofhope.stoneofhope.data.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** What the 40 Hz player emits. */
enum class GammaMode {
    /** A 400 Hz carrier pulsed 40 times a second. Audible on phone speakers and headphones. */
    Isochronic,

    /** A plain 40 Hz sine. Needs headphones or a speaker with real bass; phone speakers barely play it. */
    Pure,
}

/**
 * Streams a continuous 40 Hz tone through [AudioTrack]. Phase is carried across buffers so the wave never
 * jumps, and the first/last few milliseconds fade to avoid clicks. Not thread-safe: call from one thread.
 */
class GammaTonePlayer {
    private var track: AudioTrack? = null
    private var thread: Thread? = null

    @Volatile private var running = false

    @Volatile var mode: GammaMode = GammaMode.Isochronic

    val isPlaying: Boolean get() = running

    fun start() {
        if (running) return
        val minBytes = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBytes, CHUNK * 2 * 4))
            .build()
        track = t
        running = true
        t.play()
        thread = Thread({ render(t) }, "gamma-tone").also { it.start() }
    }

    fun stop() {
        if (!running) return
        running = false
        thread?.join(500)
        thread = null
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
    }

    private fun render(t: AudioTrack) {
        val buf = ShortArray(CHUNK)
        var n = 0L // sample index, so phase stays continuous
        while (running) {
            val m = mode
            for (i in buf.indices) {
                buf[i] = (sample(m, n) * fade(n) * AMPLITUDE * Short.MAX_VALUE).toInt().toShort()
                n++
            }
            if (t.write(buf, 0, buf.size) < 0) break
        }
    }

    private fun fade(n: Long): Double = if (n >= FADE_SAMPLES) 1.0 else n.toDouble() / FADE_SAMPLES

    companion object {
        const val FREQUENCY_HZ = 40.0
        private const val CARRIER_HZ = 400.0
        private const val SAMPLE_RATE = 44_100
        private const val CHUNK = 2_048
        private const val FADE_SAMPLES = 2_205 // 50 ms
        private const val AMPLITUDE = 0.8

        /** One sample in -1..1 at sample index [n]. 44100 / 40 is not an integer, so use time, not a table. */
        internal fun sample(mode: GammaMode, n: Long): Double {
            val t = (n % (SAMPLE_RATE.toLong() * 10)).toDouble() / SAMPLE_RATE // wrap every 10 s (both freqs divide evenly)
            return when (mode) {
                GammaMode.Pure -> sin(2 * PI * FREQUENCY_HZ * t)
                GammaMode.Isochronic -> {
                    val pulse = 0.5 * (1 - kotlin.math.cos(2 * PI * FREQUENCY_HZ * t)) // raised cosine, 40 pulses/s
                    pulse * sin(2 * PI * CARRIER_HZ * t)
                }
            }
        }
    }
}
