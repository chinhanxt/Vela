package com.wangzan101.mika.voice.turn

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The shipped model on the desktop onnxruntime (the phone run is SmartTurnLoadTest). Expected chances come from
 * tools/voice/smart_turn_fixture.py --model (Python onnxruntime on the same file).
 */
class SmartTurnTest {
    /** Unit tests run in app/. */
    private val model = File("src/main/assets/${SmartTurn.MODEL}").takeIf { it.isFile } ?: File("app/src/main/assets/${SmartTurn.MODEL}")

    @After fun forget() = SmartTurn.install { throw FileNotFoundException("no model in this test") }

    @Test fun aFinishedSentenceSoundsDoneAndACutOneDoesNot() {
        SmartTurn.load(model.readBytes()).use { smart ->
            val cut = smart.endChance(pcm("short"))   // cut 1.5 s into the sentence
            val done = smart.endChance(pcm("long"))   // ends on the end of the sentence
            // int8 sums round differently from one processor to the next: the same file gave 0.015 here and 0.064 on a CI machine
            assertEquals(0.015142f, cut, 0.1f)
            assertEquals(0.765238f, done, 0.1f)
            assertTrue("cut $cut", cut < .5f)
            assertTrue("done $done", done > .5f)
            assertTrue(smart.endChance(ShortArray(0)) in 0f..1f)
        }
    }

    @Test fun oneRunIsQuick() {
        SmartTurn.load(model.readBytes()).use { smart ->
            val pcm = pcm("long")
            repeat(5) { smart.endChance(pcm) }
            val runs = 20
            val start = System.nanoTime()
            repeat(runs) { smart.endChance(pcm) }
            println("SmartTurn.endChance(8 s) on this laptop: %.2f ms".format((System.nanoTime() - start) / 1e6 / runs))
        }
    }

    @Test fun aMissingOrDamagedModelGivesNullOnceAndForAll() {
        var reads = 0
        SmartTurn.install { reads++; throw FileNotFoundException(SmartTurn.MODEL) }
        assertNull(SmartTurn.open())
        assertNull(SmartTurn.open())
        assertEquals("no second try", 1, reads)

        SmartTurn.install { ByteArray(1000) { it.toByte() } }
        assertNull(SmartTurn.open())
    }

    @Test fun theJudgeIsKeptForTheNextUser() {
        var reads = 0
        SmartTurn.install { reads++; model.readBytes() }
        val first = SmartTurn.open()!!
        first.close()
        SmartTurn.open()!!.use { assertTrue(it === first) }
        assertEquals(1, reads)
    }


    private fun pcm(name: String): ShortArray {
        val bytes = javaClass.getResourceAsStream("/smart-turn/$name.pcm")!!.use { it.readBytes() }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { b -> ShortArray(b.remaining()).also { b.get(it) } }
    }
}
