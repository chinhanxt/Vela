package com.wangzan101.mika.voice.turn

import android.content.res.AssetManager
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.concurrent.atomic.AtomicReference

/**
 * The chance that 16 kHz sound contains a human voice, by the Silero network (about 200 KB) that ships with the app.
 * It tells speech from fans, traffic, dishes and knocks, which loudness alone cannot. One user at a time, one thread.
 */
internal class VoiceSense private constructor(private val vad: Vad) : AutoCloseable {
    private val window = FloatArray(WINDOW)
    private var filled = 0
    private var last = 0f

    /** The highest chance in the windows completed by these samples; the previous answer when none was completed. */
    fun chance(pcm: ShortArray, count: Int = pcm.size): Float {
        var best = -1f
        for (i in 0 until count) {
            window[filled++] = pcm[i] / 32768f
            if (filled == WINDOW) {
                filled = 0
                best = maxOf(best, vad.compute(window))
            }
        }
        if (best >= 0f) last = best
        return last
    }

    /** Kept for the next user: loading takes far longer than forgetting. */
    override fun close() {
        filled = 0
        last = 0f
        runCatching { vad.reset() }
        if (!spare.compareAndSet(null, this)) runCatching { vad.release() }
    }

    companion object {
        private const val WINDOW = 512
        private const val MODEL = "voice-models/silero-vad.int8.onnx"
        private val spare = AtomicReference<VoiceSense?>()
        @Volatile private var assets: AssetManager? = null
        @Volatile private var broken = false

        /** Call once at start; without it, or on a processor the library lacks, [open] gives null and loudness decides. */
        fun install(assets: AssetManager) { this.assets = assets }

        fun open(): VoiceSense? {
            spare.getAndSet(null)?.let { return it }
            val from = assets ?: return null
            if (broken) return null
            return try {
                VoiceSense(Vad(from, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = MODEL, windowSize = WINDOW), sampleRate = 16_000, numThreads = 1)))
            } catch (e: Throwable) {
                // UnsatisfiedLinkError on other processors, IllegalArgumentException for a damaged file
                broken = true
                Log.w("VoiceSense", "voice detection unavailable", e)
                null
            }
        }
    }
}
