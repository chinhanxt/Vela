package com.wangzan101.mika.velahub.orb

import com.wangzan101.mika.velahub.orb.TurnClock.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TurnClockTest {
    @Test fun stagesAreMeasuredFromTheEndOfSpeech() {
        var t = 1_000L
        val c = TurnClock { t }
        c.mark(Stage.SpeechEnd); t = 1_420; c.mark(Stage.Words); t = 1_430; c.mark(Stage.Sent); t = 2_310; c.mark(Stage.FirstSound)
        assertEquals("VelaLatency words=420 sent=430 text=- sound=1310 acted=-", c.line())
    }

    @Test fun aStageCountsOnlyTheFirstTime() {
        var t = 0L
        val c = TurnClock { t }
        c.mark(Stage.SpeechEnd)
        t = 500; c.mark(Stage.FirstText)
        t = 900; c.mark(Stage.FirstText)
        t = 950; c.mark(Stage.SpeechEnd)
        assertEquals("VelaLatency words=- sent=- text=500 sound=- acted=-", c.line())
    }

    @Test fun noSpeechEndNoLine() {
        val c = TurnClock { 5L }
        c.mark(Stage.Words); c.mark(Stage.Sent)
        assertNull(c.line())
    }
}
