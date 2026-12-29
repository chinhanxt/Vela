package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.reflex.live.LiveTurn.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTurnTest {
    private val pauses = ArrayList<Int>()
    private val t = LiveTurn({ 500 }, { pauses += it }).apply { begin() }
    private fun say(ms: Int) = List(ms / 20) { t.block(true) }
    private fun hush(ms: Int) = List(ms / 20) { t.block(false) }

    @Test fun aFinishedSentenceIsOverAfterTheUsualPause() {
        say(1_000)
        assertEquals(1, hush(200).count { it == Next.Ask })
        t.judged(t.pause, .95f)
        assertFalse(Next.Over in hush(280))
        assertEquals(Next.Over, hush(20).last())
        // said once
        assertFalse(Next.Over in hush(2_000))
    }

    /** Nobody else ends a turn, so every sentence has to end some time. */
    @Test fun anUnfinishedOneGetsLongerButNotForEver() {
        say(1_000); hush(200)
        t.judged(t.pause, .5f)
        assertFalse(Next.Over in hush(900))
        assertEquals(1, hush(2_000).count { it == Next.Over })
    }

    @Test fun aShortYesIsHeardToo() {
        say(160)
        assertFalse(Next.Over in hush(700))
        assertEquals(1, hush(2_000).count { it == Next.Over })
    }

    @Test fun silenceAloneIsNoTurn() { assertFalse(Next.Over in hush(10_000)) }

    @Test fun whoSpeaksOnIsJudgedAnew() {
        say(600); hush(200)
        val first = t.pause
        say(400)
        t.judged(first, .99f)
        assertEquals(1, hush(600).count { it == Next.Ask })
        assertFalse(Next.Over in hush(400))
        t.judged(t.pause, .99f)
        assertTrue(Next.Over in hush(40))
    }

    @Test fun aClickIsNoSentence() {
        say(40); assertFalse(Next.Ask in hush(3_000))
        // nor does one spoil the pause
        say(500); hush(200); t.judged(t.pause, .9f); say(40)
        assertTrue(Next.Over in hush(400))
    }

    @Test fun aCommaIsLearntFromAndNotTakenForTheEnd() {
        // "Vào cài đặt, tìm chỗ chỉnh cỡ chữ": the first half sounds finished by itself
        say(800); hush(200); t.judged(t.pause, .9f)
        assertFalse(Next.Over in hush(200) + say(500))
        assertEquals(1, pauses.size)
        assertEquals(400.0, pauses[0].toDouble(), 25.0)
        // a breath drawn at the very moment
        hush(480); t.judged(t.pause, .9f)
        assertFalse(Next.Over in say(40))
    }

    /** "Dừng lại" said over the work is over before anybody listens properly: the silence after it still ends the turn. */
    @Test fun whatWasSaidBeforeCounts() {
        t.begin(500)
        val ends = (1..100).map { t.block(false) }
        assertEquals(1, ends.count { it == LiveTurn.Next.Over })
        t.begin()
        assertEquals(0, (1..100).count { t.block(false) != LiveTurn.Next.Go })
    }
}
