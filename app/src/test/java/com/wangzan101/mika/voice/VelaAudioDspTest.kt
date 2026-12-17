package com.wangzan101.mika.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class VelaAudioDspTest {
    private fun rms(samples: ShortArray, from: Int = 0, to: Int = samples.size): Double {
        var sum = 0.0
        for (i in from until to) {
            val s = samples[i].toDouble()
            sum += s * s
        }
        return sqrt(sum / (to - from))
    }

    @Test fun highPassAttenuates40HzRumbleOver12DbWhilePreserving1kHzSpeech() {
        val sampleRate = 16_000
        val count = sampleRate

        val rumble = ShortArray(count) { i ->
            (10_000.0 * sin(2.0 * PI * 40.0 * i / sampleRate)).roundToInt().toShort()
        }
        val rumbleRmsBefore = rms(rumble, count / 2, count)
        BiquadHighPass80Hz(sampleRate).processInPlace(rumble)
        val rumbleRmsAfter = rms(rumble, count / 2, count)
        val rumbleAttenDb = 20.0 * log10(rumbleRmsBefore / rumbleRmsAfter.coerceAtLeast(1e-6))
        assertTrue("Expected > 12 dB attenuation at 40 Hz, got $rumbleAttenDb dB", rumbleAttenDb > 12.0)

        val speech = ShortArray(count) { i ->
            (10_000.0 * sin(2.0 * PI * 1_000.0 * i / sampleRate)).roundToInt().toShort()
        }
        val speechRmsBefore = rms(speech, count / 2, count)
        BiquadHighPass80Hz(sampleRate).processInPlace(speech)
        val speechRmsAfter = rms(speech, count / 2, count)
        val speechAttenDb = 20.0 * log10(speechRmsBefore / speechRmsAfter.coerceAtLeast(1e-6))
        assertTrue("Expected < 0.5 dB attenuation at 1 kHz, got $speechAttenDb dB", speechAttenDb < 0.5)
    }

    @Test fun highPassBytesStripsDcOffsetInPlace() {
        val sampleRate = 16_000
        val dc = ShortArray(sampleRate) { 3_000 }
        val bytes = Pcm16.toBytes(dc)
        BiquadHighPass80Hz(sampleRate).processPcm16LeBytesInPlace(bytes)
        val out = Pcm16.toSamples(bytes)
        val tailRms = rms(out, sampleRate / 2, sampleRate)
        assertTrue("Expected DC offset stripped, tail RMS was $tailRms", tailRms < 5.0)
    }

    @Test fun enhanceRecordedSpeechBoostsQuietVoiceWithoutClippingOrAmplifyingSilence() {
        val sampleRate = 16_000
        // 0.4s quiet ambient noise + 0.6s quiet 400 Hz speech
        val quietSpeech = ShortArray(sampleRate) { i ->
            if (i < sampleRate * 4 / 10) {
                if (i % 2 == 0) 45 else -45
            } else {
                (900.0 * sin(2.0 * PI * 400.0 * i / sampleRate)).roundToInt().toShort()
            }
        }
        val speechRmsBefore = rms(quietSpeech, sampleRate / 2, sampleRate)
        val activePostRms = VelaAudioDsp.enhanceRecordedSpeechInPlace(quietSpeech, sampleRate)
        val speechRmsAfter = rms(quietSpeech, sampleRate / 2, sampleRate)
        val maxAbs = quietSpeech.maxOf { abs(it.toInt()) }

        assertTrue("Quiet speech should be boosted: $speechRmsBefore -> $speechRmsAfter", speechRmsAfter > speechRmsBefore * 2.5)
        assertTrue("Peak must respect soft-clipping ceiling 31000, got $maxAbs", maxAbs <= 31_000)
        assertTrue("Active post-DSP RMS should reflect boosted speech: $activePostRms", activePostRms in 0.05f..0.25f)

        // Dead silence must not be amplified
        val silence = ShortArray(3_200) { i -> if (i % 3 == 0) 10 else -10 }
        val silenceRms = VelaAudioDsp.enhanceRecordedSpeechInPlace(silence, sampleRate)
        assertTrue("Dead silence must remain quiet, got $silenceRms", silenceRms < 0.005f)
        assertTrue(silence.maxOf { abs(it.toInt()) } <= 15)
    }

    @Test fun cosineMicroFadeStartsAtZeroAndRampsSmoothly() {
        val sampleRate = 48_000
        val totalSamples = sampleRate * 20 / 1_000 // 20 ms
        val samples = ShortArray(totalSamples) { 10_000 }
        val bytes = Pcm16.toBytes(samples)

        VelaAudioDsp.applyCosineMicroFadePcm16Le(bytes, bytes.size, sampleRate = sampleRate, fadeInMs = 4, fadeOutMs = 4)
        val faded = Pcm16.toSamples(bytes)

        assertEquals(0, faded[0].toInt())
        assertTrue("Mid-fade sample should be attenuated", faded[96].toInt() in 4_500..5_500)
        assertEquals(10_000, faded[totalSamples / 2].toInt())
        assertEquals(0, faded[totalSamples - 1].toInt())
    }

    @Test fun normalizesVietnameseShorthandCurrencyPhonesAndTitlesForTts() {
        assertEquals("Giá 50 nghìn", VelaAudioDsp.normalizeVietnameseForTts("Giá 50k"))
        assertEquals("Từ 100 đến 200 nghìn", VelaAudioDsp.normalizeVietnameseForTts("Từ 100-200k"))
        assertEquals("Khoảng 1 phẩy 5 triệu", VelaAudioDsp.normalizeVietnameseForTts("Khoảng 1.5tr"))
        assertEquals("Khoảng 2 phẩy 5 triệu", VelaAudioDsp.normalizeVietnameseForTts("Khoảng 2,5tr"))
        assertEquals("Gọi 028 3822 1234", VelaAudioDsp.normalizeVietnameseForTts("Gọi 028.3822.1234"))
        assertEquals("Bác sĩ chuyên khoa 2 Minh", VelaAudioDsp.normalizeVietnameseForTts("BS.CK2 Minh"))
    }

    @Test fun chunkerStripsFencedCodeAndPreservesListsAndVietnameseAbbreviations() {
        val md = """
            Chào bác, hãy làm theo 2 bước:
            1. Gặp BS. Minh tại TP. HCM ở Q. 1 nhé.
            ```kotlin
            fun secretCode() { println("should not be read") }
            ```
            2. Giá khám là 150k.
        """.trimIndent()
        val plain = FastSpeechChunker.stripMarkdown(md)
        assertFalse(plain.contains("secretCode"))
        assertFalse(plain.contains("println"))
        assertTrue(plain.contains("150 nghìn"))

        val chunks = FastSpeechChunker.chunk(
            "1. Gặp BS. Minh ở TP. HCM. 2. Gặp ThS. Lan ở Q. 3.",
            firstMaxChars = 68,
            nextMaxChars = 220,
        )
        assertEquals("1. Gặp BS. Minh ở TP. HCM.", chunks.first())
        assertEquals("2. Gặp ThS. Lan ở Q. 3.", chunks[1])
    }

    @Test fun resampleDownsamplingPreservesExpectedLength() {
        val src = ShortArray(4_800) { i -> (5_000.0 * sin(2.0 * PI * 440.0 * i / 48_000.0)).roundToInt().toShort() }
        val dst = Pcm16.resample(src, 48_000, 16_000)
        assertEquals(1_600, dst.size)
    }
}
