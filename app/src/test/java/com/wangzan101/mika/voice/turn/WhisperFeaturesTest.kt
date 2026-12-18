package com.wangzan101.mika.voice.turn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Fixtures from tools/voice/smart_turn_fixture.py (transformers' WhisperFeatureExtractor, as in smart-turn inference.py). */
class WhisperFeaturesTest {
    @Test fun matchesTheWhisperExtractor() {
        for (name in listOf("short", "long")) {
            val got = WhisperFeatures.of(pcm(name))
            val want = features(name)
            assertEquals(80 * 800, got.size)
            val diff = maxDiff(got, want)
            println("WhisperFeatures $name: max diff $diff")
            assertTrue("$name: max diff $diff", diff < 2e-3f)
        }
    }

    @Test fun silenceDoesNotProduceNaN() {
        for (pcm in listOf(ShortArray(WhisperFeatures.SECONDS * 16_000), ShortArray(0), ShortArray(3) { 7 })) {
            val got = WhisperFeatures.of(pcm)
            assertEquals(80 * 800, got.size)
            assertTrue(got.all { it.isFinite() })
        }
    }

    /** Smart Turn runs on every pause: the features of 8 s must take a small part of its budget. Prints the time. */
    @Test fun eightSecondsAreQuick() {
        val pcm = pcm("long")
        repeat(5) { WhisperFeatures.of(pcm) } // let the JIT compile it
        val runs = 20
        val start = System.nanoTime()
        repeat(runs) { WhisperFeatures.of(pcm) }
        val ms = (System.nanoTime() - start) / 1e6 / runs
        println("WhisperFeatures.of(8 s): %.2f ms".format(ms))
        assertTrue("$ms ms", ms < 100)
    }

    private fun bytes(name: String): ByteBuffer =
        ByteBuffer.wrap(javaClass.getResourceAsStream("/smart-turn/$name")!!.use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)

    private fun pcm(name: String): ShortArray = bytes("$name.pcm").asShortBuffer().let { b -> ShortArray(b.remaining()).also { b.get(it) } }

    private fun features(name: String): FloatArray = bytes("$name.features.f32").asFloatBuffer().let { b -> FloatArray(b.remaining()).also { b.get(it) } }

    private fun maxDiff(a: FloatArray, b: FloatArray): Float = a.indices.maxOf { abs(a[it] - b[it]) }
}
