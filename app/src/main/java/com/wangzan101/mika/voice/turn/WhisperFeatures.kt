package com.wangzan101.mika.voice.turn

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The input of Smart Turn v3: Whisper log-mel features of the last [SECONDS] of 16 kHz speech, made the way
 * pipecat-ai/smart-turn `inference.py` makes them with transformers' `WhisperFeatureExtractor(chunk_length = 8)`:
 * zeros in front when shorter, zero mean and unit variance over the 8 s, a periodic Hann window of 400 samples every
 * 160 with the edges mirrored, 80 Slaney mel bands up to 8 kHz, `log10(max(x, 1e-10))`, the last frame dropped,
 * floored at the top minus 8, then `(x + 4) / 4`. Checked against the Python extractor by WhisperFeaturesTest.
 */
internal object WhisperFeatures {
    const val SECONDS = 8
    const val MELS = 80
    const val FRAMES = SECONDS * 16_000 / 160

    private const val N_FFT = 400
    private const val HOP = 160
    private const val BINS = N_FFT / 2 + 1
    private const val SAMPLES = SECONDS * 16_000

    /** 80 × 800 numbers, `[mel][frame]` (the `input_features` tensor `[1, 80, 800]` without the batch). */
    fun of(pcm: ShortArray): FloatArray {
        // the last 8 s, zeros in front, scaled like soundfile's floats, then zero mean and unit variance
        val audio = DoubleArray(SAMPLES)
        val take = minOf(pcm.size, SAMPLES)
        val from = pcm.size - take
        for (i in 0 until take) audio[SAMPLES - take + i] = pcm[from + i] / 32768.0
        var mean = 0.0
        for (x in audio) mean += x
        mean /= SAMPLES
        var variance = 0.0
        for (x in audio) variance += (x - mean) * (x - mean)
        variance /= SAMPLES
        val scale = 1.0 / sqrt(variance + 1e-7)
        // centred frames: N_FFT / 2 mirrored samples on each side (numpy "reflect", the edge not repeated)
        val half = N_FFT / 2
        val padded = DoubleArray(SAMPLES + N_FFT)
        for (i in padded.indices) {
            var j = i - half
            if (j < 0) j = -j else if (j >= SAMPLES) j = 2 * (SAMPLES - 1) - j
            padded[i] = (audio[j] - mean) * scale
        }
        val out = FloatArray(MELS * FRAMES)
        val frame = DoubleArray(N_FFT)
        val power = DoubleArray(BINS)
        val scratch = Array(4) { DoubleArray(N_FFT) }
        val logs = DoubleArray(MELS * FRAMES)
        var top = Double.NEGATIVE_INFINITY
        for (f in 0 until FRAMES) {
            val start = f * HOP
            for (n in 0 until N_FFT) frame[n] = padded[start + n] * window[n]
            spectrum(frame, power, scratch[0], scratch[1], scratch[2], scratch[3])
            for (m in 0 until MELS) {
                val row = filters[m]
                var sum = 0.0
                for (k in firstBin[m] until lastBin[m]) sum += row[k] * power[k]
                val v = log10(max(sum, 1e-10))
                logs[m * FRAMES + f] = v
                if (v > top) top = v
            }
        }
        val floor = top - 8.0
        for (i in logs.indices) out[i] = ((max(logs[i], floor) + 4.0) / 4.0).toFloat()
        return out
    }

    /**
     * |DFT|² of one 400-sample frame for bins 0..200. Whisper's DFT has 400 points (no padding to 512), so this is a
     * mixed-radix FFT (Stockham, 5·5·4·4); [re], [im], [re2], [im2] are 400-long scratch arrays.
     */
    private fun spectrum(frame: DoubleArray, power: DoubleArray, re: DoubleArray, im: DoubleArray, re2: DoubleArray, im2: DoubleArray) {
        frame.copyInto(re)
        im.fill(0.0)
        var xr = re; var xi = im; var yr = re2; var yi = im2
        var n = N_FFT
        var s = 1
        val ar = DoubleArray(5)
        val ai = DoubleArray(5)
        for (p in RADICES) {
            val m = n / p
            val step = N_FFT / n // twiddle w_n^t = table[t * step]
            val unit = N_FFT / p // W_p^t = table[t * unit]
            for (j in 0 until m) for (k in 0 until s) {
                for (q in 0 until p) {
                    val at = k + s * (j + q * m)
                    ar[q] = xr[at]; ai[q] = xi[at]
                }
                for (r in 0 until p) {
                    var sr = 0.0
                    var si = 0.0
                    for (q in 0 until p) {
                        val t = (q * r % p) * unit
                        val c = cosTable[t]; val d = -sinTable[t]
                        sr += ar[q] * c - ai[q] * d
                        si += ar[q] * d + ai[q] * c
                    }
                    val t = (j * r * step) % N_FFT
                    val c = cosTable[t]; val d = -sinTable[t]
                    val at = k + s * (p * j + r)
                    yr[at] = sr * c - si * d
                    yi[at] = sr * d + si * c
                }
            }
            n = m
            s *= p
            val tr = xr; xr = yr; yr = tr
            val ti = xi; xi = yi; yi = ti
        }
        for (k in 0 until BINS) power[k] = xr[k] * xr[k] + xi[k] * xi[k]
    }

    private val RADICES = intArrayOf(5, 5, 4, 4)

    // initialised in this order: the filters below need the mel step
    private val logStep = 27.0 / ln(6.4)
    private val window = DoubleArray(N_FFT) { 0.5 - 0.5 * cos(2 * PI * it / N_FFT) }
    private val cosTable = DoubleArray(N_FFT) { cos(2 * PI * it / N_FFT) }
    private val sinTable = DoubleArray(N_FFT) { sin(2 * PI * it / N_FFT) }

    /** Slaney-style triangles with Slaney area normalisation, as transformers' `mel_filter_bank`. */
    private val filters: Array<DoubleArray> = run {
        val edges = DoubleArray(MELS + 2).also { e ->
            val top = hzToMel(8000.0)
            for (i in e.indices) e[i] = melToHz(top * i / (MELS + 1))
        }
        Array(MELS) { m ->
            DoubleArray(BINS) { k ->
                val hz = 8000.0 * k / (BINS - 1)
                val down = (hz - edges[m]) / (edges[m + 1] - edges[m])
                val up = (edges[m + 2] - hz) / (edges[m + 2] - edges[m + 1])
                max(0.0, minOf(down, up)) * 2.0 / (edges[m + 2] - edges[m])
            }
        }
    }
    private val firstBin = IntArray(MELS) { m -> filters[m].indexOfFirst { it > 0 }.coerceAtLeast(0) }
    private val lastBin = IntArray(MELS) { m -> filters[m].indexOfLast { it > 0 } + 1 }

    private const val MIN_LOG_HZ = 1000.0
    private const val MIN_LOG_MEL = 15.0

    private fun hzToMel(hz: Double) = if (hz < MIN_LOG_HZ) 3.0 * hz / 200.0 else MIN_LOG_MEL + ln(hz / MIN_LOG_HZ) * logStep
    private fun melToHz(mel: Double) = if (mel < MIN_LOG_MEL) 200.0 * mel / 3.0 else MIN_LOG_HZ * exp((mel - MIN_LOG_MEL) / logStep)
}
