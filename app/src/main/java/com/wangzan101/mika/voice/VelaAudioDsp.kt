package com.wangzan101.mika.voice

import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Stateful 2nd-order Butterworth high-pass filter (fc = 82 Hz, Q = 0.7071) using
 * Direct Form II Transposed for zero-allocation removal of DC offset, engine rumble,
 * wind buffeting, and 50 Hz AC hum.
 */
class BiquadHighPass80Hz(sampleRate: Int) {
    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double
    private var z1 = 0.0
    private var z2 = 0.0

    init {
        val rate = sampleRate.coerceAtLeast(1_000).toDouble()
        val fc = 82.0.coerceAtMost(rate * 0.45)
        val q = 0.7071
        val w0 = 2.0 * PI * fc / rate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = ((1.0 + cosW0) * 0.5) / a0
        b1 = -(1.0 + cosW0) / a0
        b2 = ((1.0 + cosW0) * 0.5) / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    fun processInPlace(samples: ShortArray, offset: Int = 0, length: Int = samples.size) {
        val start = offset.coerceAtLeast(0)
        val end = (start.toLong() + length.coerceAtLeast(0)).coerceAtMost(samples.size.toLong()).toInt()
        if (start >= end) return
        var s1 = z1
        var s2 = z2
        for (i in start until end) {
            val x = samples[i].toDouble()
            val y = b0 * x + s1
            s1 = b1 * x - a1 * y + s2
            s2 = b2 * x - a2 * y
            val clamped = y.roundToInt().coerceIn(-32768, 32767)
            samples[i] = clamped.toShort()
        }
        z1 = s1
        z2 = s2
    }

    fun processPcm16LeBytesInPlace(bytes: ByteArray, length: Int = bytes.size) {
        val end = length.coerceIn(0, bytes.size) and -2
        if (end <= 0) return
        var s1 = z1
        var s2 = z2
        var i = 0
        while (i < end) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt() shl 8
            val x = (lo or hi).toShort().toDouble()
            val y = b0 * x + s1
            s1 = b1 * x - a1 * y + s2
            s2 = b2 * x - a2 * y
            val out = y.roundToInt().coerceIn(-32768, 32767)
            bytes[i] = (out and 0xFF).toByte()
            bytes[i + 1] = ((out shr 8) and 0xFF).toByte()
            i += 2
        }
        z1 = s1
        z2 = s2
    }
}

/**
 * On-device pure-JVM DSP primitives and Android hardware AudioFX helpers for voice capture and TTS mastering.
 */
object VelaAudioDsp {
    private const val TARGET_RMS_MINUS_19_DBFS = 3676.6f
    private const val MAX_RECORD_GAIN = 5.5f
    private const val MIN_ACTIVE_SPEECH_RMS = 60f
    private const val NOISE_GATE_FLOOR_GAIN = 0.25118864f // -12 dB
    private const val SOFT_CLIP_KNEE = 26000.0
    private const val SOFT_CLIP_CEILING = 31000.0

    private val MEDICAL_CK2 = Regex("(?<![\\p{L}\\d])BS\\.?\\s*CK\\s*(?:2|II)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    private val MEDICAL_CK1 = Regex("(?<![\\p{L}\\d])BS\\.?\\s*CK\\s*(?:1|I)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    private val DOTTED_PHONE = Regex("(?<!\\d)(0\\d{1,3}(?:\\.\\d{2,4}){2,3})(?!\\d)")
    private val RANGE_CURRENCY = Regex("(?<![\\p{L}\\d])(\\d+(?:[.,]\\d+)?)\\s*[-\\u2013]\\s*(\\d+(?:[.,]\\d+)?)\\s*([kK]|[tT][rR])(?![\\p{L}\\d])")
    private val SINGLE_CURRENCY = Regex("(?<![\\p{L}\\d])(\\d+(?:[.,]\\d+)?)\\s*([kK]|[tT][rR])(?![\\p{L}\\d])")

    /**
     * Enhances recorded 16-bit mono PCM in-place:
     * 1. Runs 82 Hz Butterworth high-pass filter.
     * 2. Computes 20 ms frame RMS percentiles (p15 noise floor, p90 speech level).
     * 3. Applies smooth soft-knee noise gate (attack = 3 ms, release = 80 ms, -12 dB attenuation).
     * 4. Applies peak-protected RMS auto-gain normalization toward -19 dBFS (maxGain = 5.5x,
     *    soft-clipping tanh ceiling at 31000) without amplifying dead silence.
     *
     * @return active post-DSP RMS normalized to 0..1.
     */
    fun enhanceRecordedSpeechInPlace(samples: ShortArray, sampleRate: Int = 16000): Float {
        if (samples.isEmpty()) return 0f
        val rate = sampleRate.coerceAtLeast(1_000)
        BiquadHighPass80Hz(rate).processInPlace(samples)

        val frameLen = (rate * 20 / 1_000).coerceAtLeast(1)
        val numFrames = (samples.size + frameLen - 1) / frameLen
        val frameRms = FloatArray(numFrames)
        for (f in 0 until numFrames) {
            val start = f * frameLen
            val end = minOf(start + frameLen, samples.size)
            var sum = 0.0
            for (i in start until end) {
                val s = samples[i].toDouble()
                sum += s * s
            }
            frameRms[f] = sqrt(sum / (end - start)).toFloat()
        }

        val sorted = frameRms.copyOf()
        sorted.sort()
        val p15 = percentile(sorted, 0.15f)
        val p90 = percentile(sorted, 0.90f)

        val gateLow: Float
        val gateHigh: Float
        val autoGain: Float

        if (p90 <= MIN_ACTIVE_SPEECH_RMS) {
            // Pure silence or very low ambient noise: attenuate noise floor, never amplify.
            gateLow = MIN_ACTIVE_SPEECH_RMS
            gateHigh = MIN_ACTIVE_SPEECH_RMS * 2f
            autoGain = 1f
        } else if (p90 > p15 * 1.8f) {
            gateLow = maxOf(p15 * 1.35f, 40f)
            gateHigh = maxOf(gateLow + 40f, minOf(p15 * 2.4f, maxOf(p90 * 0.72f, gateLow + 40f)))
            var activeSumSq = 0.0
            var activeCount = 0
            for (f in 0 until numFrames) {
                if (frameRms[f] >= gateHigh) {
                    val r = frameRms[f].toDouble()
                    activeSumSq += r * r
                    activeCount++
                }
            }
            val activeRms = if (activeCount > 0) sqrt(activeSumSq / activeCount).toFloat() else p90
            autoGain = if (activeRms > MIN_ACTIVE_SPEECH_RMS) {
                (TARGET_RMS_MINUS_19_DBFS / activeRms).coerceIn(0.5f, MAX_RECORD_GAIN)
            } else {
                1f
            }
        } else {
            // Continuous speech or steady tone without quiet pauses: skip noise gating, normalize cleanly.
            gateLow = 0f
            gateHigh = 0f
            autoGain = (TARGET_RMS_MINUS_19_DBFS / p90).coerceIn(0.5f, MAX_RECORD_GAIN)
        }

        val attackCoeff = exp(-1.0 / (0.003 * rate)).toFloat()
        val releaseCoeff = exp(-1.0 / (0.080 * rate)).toFloat()
        var gateEnv = 1f

        var postActiveSumSq = 0.0
        var postActiveSamples = 0
        var postAllSumSq = 0.0

        for (f in 0 until numFrames) {
            val rms = frameRms[f]
            val targetGate = when {
                gateHigh <= gateLow -> 1f
                rms <= gateLow -> NOISE_GATE_FLOOR_GAIN
                rms >= gateHigh -> 1f
                else -> {
                    val t = (rms - gateLow) / (gateHigh - gateLow)
                    NOISE_GATE_FLOOR_GAIN + (1f - NOISE_GATE_FLOOR_GAIN) * t
                }
            }
            val isActiveFrame = targetGate >= 0.9f
            val start = f * frameLen
            val end = minOf(start + frameLen, samples.size)
            for (i in start until end) {
                val coeff = if (targetGate > gateEnv) attackCoeff else releaseCoeff
                gateEnv = coeff * gateEnv + (1f - coeff) * targetGate
                val scaled = samples[i].toDouble() * gateEnv.toDouble() * autoGain.toDouble()
                val limited = softClip31000(scaled)
                val outShort = limited.roundToInt().coerceIn(-32768, 32767).toShort()
                samples[i] = outShort
                val outD = outShort.toDouble()
                val sq = outD * outD
                postAllSumSq += sq
                if (isActiveFrame) {
                    postActiveSumSq += sq
                    postActiveSamples++
                }
            }
        }

        val finalRms = if (postActiveSamples > 0) {
            sqrt(postActiveSumSq / postActiveSamples)
        } else {
            sqrt(postAllSumSq / samples.size)
        }
        return (finalRms / 32768.0).toFloat()
    }

    /**
     * Zero-allocation in-place raised-cosine micro-fade on signed 16-bit little-endian PCM buffers
     * to prevent onset and tail clicks across chunks/sentences.
     */
    fun applyCosineMicroFadePcm16Le(
        bytes: ByteArray,
        length: Int = bytes.size,
        sampleRate: Int = 48000,
        fadeInMs: Int = 4,
        fadeOutMs: Int = 0,
        channels: Int = 1,
    ) {
        val ch = channels.coerceAtLeast(1)
        val frameBytes = ch * 2
        val safeBytes = (length.coerceIn(0, bytes.size) / frameBytes) * frameBytes
        val totalFrames = (safeBytes / 2) / ch
        if (totalFrames <= 0) return
        val rate = sampleRate.coerceAtLeast(1_000)

        val fadeInFrames = if (fadeInMs > 0) {
            ((rate.toLong() * fadeInMs) / 1_000L).toInt().coerceIn(0, totalFrames)
        } else {
            0
        }
        for (frame in 0 until fadeInFrames) {
            val gain = 0.5 * (1.0 - cos(PI * frame / fadeInFrames))
            val frameBaseByte = frame * frameBytes
            for (c in 0 until ch) {
                scalePcm16SampleInPlace(bytes, frameBaseByte + c * 2, gain)
            }
        }

        val fadeOutFrames = if (fadeOutMs > 0) {
            ((rate.toLong() * fadeOutMs) / 1_000L).toInt().coerceIn(0, totalFrames)
        } else {
            0
        }
        if (fadeOutFrames > 0) {
            val startOut = totalFrames - fadeOutFrames
            for (k in 0 until fadeOutFrames) {
                val gain = 0.5 * (1.0 + cos(PI * (k + 1) / fadeOutFrames))
                val frameBaseByte = (startOut + k) * frameBytes
                for (c in 0 until ch) {
                    scalePcm16SampleInPlace(bytes, frameBaseByte + c * 2, gain)
                }
            }
        }
    }

    /**
     * Normalizes common Vietnamese shorthand (currency, ranges, dotted phone numbers, medical titles)
     * into natural spoken Vietnamese for TTS synthesis.
     */
    fun normalizeVietnameseForTts(raw: String): String {
        if (raw.isEmpty()) return raw
        var s = MEDICAL_CK2.replace(raw, "Bác sĩ chuyên khoa 2")
        s = MEDICAL_CK1.replace(s, "Bác sĩ chuyên khoa 1")
        s = DOTTED_PHONE.replace(s) { m -> m.groupValues[1].replace('.', ' ') }
        s = RANGE_CURRENCY.replace(s) { m ->
            val first = expandDecimal(m.groupValues[1])
            val second = expandDecimal(m.groupValues[2])
            val unit = if (m.groupValues[3].equals("k", ignoreCase = true)) "nghìn" else "triệu"
            "$first đến $second $unit"
        }
        s = SINGLE_CURRENCY.replace(s) { m ->
            val num = expandDecimal(m.groupValues[1])
            val unit = if (m.groupValues[2].equals("k", ignoreCase = true)) "nghìn" else "triệu"
            "$num $unit"
        }
        return s
    }

    /**
     * Attaches Android hardware capture effects (NS, AGC, AEC) when supported by the device HAL.
     * Wrapped in [runCatching] so JVM unit tests and unsupported OEM HALs never throw.
     */
    fun attachRecorderEffects(audioSessionId: Int, enableEchoCancel: Boolean = true): AutoCloseable {
        if (audioSessionId <= 0) return EmptyCloseable
        val created = ArrayList<AudioEffect>(3)
        attachEffect(created, {
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(audioSessionId) else null
        })
        attachEffect(created, {
            if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(audioSessionId) else null
        })
        if (enableEchoCancel) {
            attachEffect(created, {
                if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(audioSessionId) else null
            })
        }
        return if (created.isEmpty()) EmptyCloseable else EffectHandle(created)
    }

    /**
     * Attaches Android hardware playback mastering to an [android.media.AudioTrack] session.
     * Studio-mastered 48 kHz streams keep PreEq flat (with an optional +1.2 dB 3.1 kHz boost
     * for [elderClearVoice]) and pair with a transparent -0.8 dBFS limiter without LoudnessEnhancer.
     * Un-mastered non-48 kHz streams apply the 5-band speech PreEq and -0.8 dBFS limiter on API 28+,
     * falling back to LoudnessEnhancer only when DynamicsProcessing is unavailable.
     * Wrapped in [runCatching] so JVM unit tests and unsupported HALs never fail.
     */
    fun attachOutputMasteringEffects(
        audioSessionId: Int,
        elderClearVoice: Boolean = false,
        sampleRate: Int = 48_000,
        channels: Int = 1,
    ): AutoCloseable {
        if (audioSessionId <= 0) return EmptyCloseable
        val created = ArrayList<AudioEffect>(2)
        val channelCount = channels.coerceAtLeast(1)
        val isStudioMastered48k = sampleRate == 48_000
        var dpAttached = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            dpAttached = attachEffect(
                created = created,
                factory = {
                    val eq = DynamicsProcessing.Eq(true, true, 5).apply {
                        if (isStudioMastered48k) {
                            setBand(0, DynamicsProcessing.EqBand(true, 85f, 0f))
                            setBand(1, DynamicsProcessing.EqBand(true, 320f, 0f))
                            setBand(2, DynamicsProcessing.EqBand(true, 1600f, 0f))
                            setBand(3, DynamicsProcessing.EqBand(true, 3100f, if (elderClearVoice) 1.2f else 0f))
                            setBand(4, DynamicsProcessing.EqBand(true, 12000f, 0f))
                        } else {
                            setBand(0, DynamicsProcessing.EqBand(true, 85f, -4.0f))
                            setBand(1, DynamicsProcessing.EqBand(true, 320f, 1.2f))
                            setBand(2, DynamicsProcessing.EqBand(true, 1600f, 0.0f))
                            setBand(3, DynamicsProcessing.EqBand(true, 4600f, if (elderClearVoice) 3.6f else 2.6f))
                            setBand(4, DynamicsProcessing.EqBand(true, 12000f, -1.5f))
                        }
                    }
                    val limiter = DynamicsProcessing.Limiter(
                        true,
                        true,
                        0,
                        1.0f,
                        60.0f,
                        10.0f,
                        -0.8f,
                        0.0f,
                    )
                    val config = DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        channelCount,
                        true,
                        5,
                        false,
                        0,
                        false,
                        0,
                        true,
                    )
                        .setPreEqAllChannelsTo(eq)
                        .setLimiterAllChannelsTo(limiter)
                        .build()
                    DynamicsProcessing(0, audioSessionId, config)
                },
            )
        }
        if (!isStudioMastered48k && !dpAttached) {
            attachEffect(
                created = created,
                factory = { LoudnessEnhancer(audioSessionId) },
                configure = { le -> le.setTargetGain(if (elderClearVoice) 320 else 180) },
            )
        }
        return if (created.isEmpty()) EmptyCloseable else EffectHandle(created)
    }

    private fun <T : AudioEffect> attachEffect(
        created: MutableList<AudioEffect>,
        factory: () -> T?,
        configure: (T) -> Unit = {},
    ): Boolean {
        var fx: T? = null
        return runCatching {
            val instance = factory() ?: return false
            fx = instance
            created += instance
            configure(instance)
            instance.enabled = true
            true
        }.getOrElse {
            fx?.let { failed ->
                created.remove(failed)
                runCatching { failed.enabled = false }
                runCatching { failed.release() }
            }
            false
        }
    }

    private fun expandDecimal(token: String): String =
        token.replace(",", " phẩy ").replace(".", " phẩy ")

    private fun percentile(sorted: FloatArray, fraction: Float): Float {
        if (sorted.isEmpty()) return 0f
        val idx = (fraction * (sorted.size - 1)).roundToInt().coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }

    private fun softClip31000(x: Double): Double {
        val ax = abs(x)
        if (ax <= SOFT_CLIP_KNEE) return x
        val span = SOFT_CLIP_CEILING - SOFT_CLIP_KNEE
        val compressed = SOFT_CLIP_KNEE + span * tanh((ax - SOFT_CLIP_KNEE) / span)
        return if (x >= 0.0) compressed else -compressed
    }

    private fun scalePcm16SampleInPlace(bytes: ByteArray, byteOffset: Int, gain: Double) {
        val lo = bytes[byteOffset].toInt() and 0xFF
        val hi = bytes[byteOffset + 1].toInt() shl 8
        val sample = (lo or hi).toShort().toDouble()
        val scaled = (sample * gain).roundToInt().coerceIn(-32768, 32767)
        bytes[byteOffset] = (scaled and 0xFF).toByte()
        bytes[byteOffset + 1] = ((scaled shr 8) and 0xFF).toByte()
    }

    private object EmptyCloseable : AutoCloseable {
        override fun close() = Unit
    }

    private class EffectHandle(private val effects: List<AudioEffect>) : AutoCloseable {
        private val closed = AtomicBoolean(false)
        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            for (fx in effects) {
                runCatching { fx.enabled = false }
                runCatching { fx.release() }
            }
        }
    }
}
