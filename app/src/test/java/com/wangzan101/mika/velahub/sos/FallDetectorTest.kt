package com.wangzan101.mika.velahub.sos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class FallDetectorTest {
    /** Readings every 20 ms (50 Hz): (magnitude, how long) pieces, the magnitude put on the z axis. */
    private fun run(d: FallDetector, vararg pieces: Pair<(Long) -> Float, Long>, start: Long = 0L): Int {
        var t = start
        var falls = 0
        for ((g, ms) in pieces) {
            val end = t + ms
            while (t < end) { if (d.feed(0f, 0f, g(t), t)) falls++; t += 20 }
        }
        return falls
    }
    private fun c(v: Float): (Long) -> Float = { v }

    @Test fun fallThenLyingStill() {
        val falls = run(FallDetector(), c(9.8f) to 1_000, c(1.2f) to 300, c(32f) to 40, c(14f) to 200, c(9.9f) to 4_500)
        assertEquals(1, falls)
    }

    @Test fun droppedAndPickedUp() {
        val handled: (Long) -> Float = { t -> 9.8f + 6f * sin(t / 90.0).toFloat() }
        assertEquals(0, run(FallDetector(), c(9.8f) to 1_000, c(1.2f) to 300, c(32f) to 40, c(9.8f) to 1_200, handled to 3_000))
    }

    @Test fun walkingAndShakingAreNotFalls() {
        val walking: (Long) -> Float = { t -> 9.8f + 3f * sin(t / 80.0).toFloat() }
        val shaking: (Long) -> Float = { t -> 9.8f + 18f * sin(t / 30.0).toFloat() }
        assertEquals(0, run(FallDetector(), walking to 20_000, shaking to 5_000, c(9.8f) to 5_000))
    }

    @Test fun softLandingIsNoFall() {
        // dropped onto a bed: free fall, but no hard impact
        assertEquals(0, run(FallDetector(), c(9.8f) to 1_000, c(1.5f) to 250, c(15f) to 100, c(9.8f) to 5_000))
    }

    @Test fun onlyOncePerMinute() {
        val d = FallDetector()
        val one = arrayOf(c(9.8f) to 1_000L, c(1.2f) to 300L, c(32f) to 40L, c(9.9f) to 4_500L)
        assertTrue(run(d, *one) == 1)
        assertFalse(run(d, *one, start = 6_000) == 1)
        assertTrue(run(d, *one, start = 70_000) == 1)
    }
}
