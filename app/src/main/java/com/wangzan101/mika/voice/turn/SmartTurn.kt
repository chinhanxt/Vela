package com.wangzan101.mika.voice.turn

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.util.Log
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference

/**
 * The chance that the speaker has finished their turn, by pipecat-ai Smart Turn v3 (int8, about 8 MB, ships with the
 * app; source and checksum in assets/voice-models/README.md). It hears the last [WhisperFeatures.SECONDS] of the turn
 * — intonation and rhythm, not words — so "gọi cho…" with a falling pause still sounds unfinished. One user at a
 * time, one thread; a run takes tens of milliseconds, so call it off the audio loop.
 */
internal class SmartTurn private constructor(private val session: OrtSession) : AutoCloseable {
    /** Chance in [0, 1] that the turn in [pcm] (16 kHz mono, the whole turn so far) is over. */
    fun endChance(pcm: ShortArray): Float {
        val features = FloatBuffer.wrap(WhisperFeatures.of(pcm))
        OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), features, SHAPE).use { input ->
            session.run(mapOf(INPUT to input)).use { result ->
                val out = result[0] as OnnxTensor
                return out.floatBuffer.get(0).coerceIn(0f, 1f)
            }
        }
    }

    /** Kept for the next user: loading takes far longer than forgetting. */
    override fun close() {
        if (!spare.compareAndSet(null, this)) runCatching { session.close() }
    }

    companion object {
        const val MODEL = "voice-models/smart-turn-v3.onnx"

        /**
         * Vela's turns ask Smart Turn at every pause. Gate: `VoiceBench.turn` (`-e smart off|on`) must show no more
         * sentences cut off with it than without; if it does, set this to false and the pause rules alone decide.
         */
        @Volatile var enabled = true
        private const val INPUT = "input_features"
        private val SHAPE = longArrayOf(1, WhisperFeatures.MELS.toLong(), WhisperFeatures.FRAMES.toLong())
        private val spare = AtomicReference<SmartTurn?>()
        @Volatile private var model: (() -> ByteArray)? = null
        @Volatile private var broken = false

        /** Call once at start; without it, or where the library or the file is missing, [open] gives null and the old rules decide. */
        fun install(assets: AssetManager) = install { assets.open(MODEL).use { it.readBytes() } }

        /** Where the model bytes come from; tests give the file directly. */
        internal fun install(model: () -> ByteArray) {
            this.model = model
            broken = false
            spare.getAndSet(null)?.let { runCatching { it.session.close() } }
        }

        /** A ready judge, or null (not installed, or it failed once: no second try). */
        fun open(): SmartTurn? {
            spare.getAndSet(null)?.let { return it }
            val from = model ?: return null
            if (broken) return null
            return try {
                load(from())
            } catch (e: Throwable) {
                // UnsatisfiedLinkError where the library is missing, IOException for a missing asset, OrtException for a damaged file
                broken = true
                runCatching { Log.w("SmartTurn", "turn detection unavailable", e) }
                null
            }
        }

        internal fun load(bytes: ByteArray): SmartTurn {
            val options = OrtSession.SessionOptions().apply {
                setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                setIntraOpNumThreads(1)
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            return options.use { SmartTurn(OrtEnvironment.getEnvironment().createSession(bytes, it)) }
        }
    }
}
