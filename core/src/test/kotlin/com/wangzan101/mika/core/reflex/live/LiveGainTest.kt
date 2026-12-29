package com.wangzan101.mika.core.reflex.live

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGainTest {
    private fun tone(peak: Double, n: Int = 320) = ShortArray(n) { (peak * sin(2 * PI * 200 * it / 16_000)).toInt().toShort() }
    private fun db(b: ShortArray) = 20 * log10(sqrt(b.sumOf { it.toDouble() * it } / b.size).coerceAtLeast(1.0) / 32768)

    @Test fun aSoftVoiceIsBroughtUpWithinAFewWords() {
        val g = LiveGain()
        val out = List(25) { g.louder(tone(300.0), 1f) }
        assertEquals(-20.0, db(out.last()), 1.5)
        // half of it is there after a fifth of a second
        assertTrue(db(out[8]) > -30)
    }

    @Test fun aGoodVoiceIsLeftAlone() {
        val g = LiveGain()
        val loud = tone(6_000.0)
        repeat(20) { g.louder(loud, 1f) }
        assertArrayEquals(loud, g.louder(loud, 1f))
    }

    @Test fun theEmptyRoomStaysQuiet() {
        val g = LiveGain()
        repeat(200) { g.louder(tone(20.0), 0f) }
        assertEquals(0.0, g.gainDb, 0.01)
    }

    @Test fun aVoiceTheDetectorMissesStillCounts() {
        val g = LiveGain()
        repeat(50) { g.louder(tone(10.0), 0f) }
        repeat(20) { g.louder(tone(200.0), .2f) }
        assertTrue(g.gainDb > 15)
        // but not when it is sure there is none: a door, a chair
        val h = LiveGain()
        repeat(50) { h.louder(tone(10.0), 0f) }
        repeat(20) { h.louder(tone(200.0), 0f) }
        assertEquals(0.0, h.gainDb, 0.01)
    }

    @Test fun afterALongSilenceTheRoomIsLetDownAgain() {
        val g = LiveGain(28.0)
        repeat(50) { g.louder(tone(10.0), 0f) }
        assertEquals(28.0, g.gainDb, 0.01)
        repeat(400) { g.louder(tone(10.0), 0f) }
        assertTrue(g.gainDb < 9)
    }

    @Test fun aShoutAfterAWhisperNeverClips() {
        val g = LiveGain(30.0)
        val out = g.louder(tone(20_000.0), 1f)
        assertTrue(out.maxOf { abs(it.toInt()) } <= 30_000)
        repeat(10) { g.louder(tone(20_000.0), 1f) }
        assertTrue(g.gainDb < 1)
    }

    @Test fun whatWasLearntServesTheNextTalk() = assertTrue(db(LiveGain(24.0).louder(tone(300.0), 1f)) > -25)
}
