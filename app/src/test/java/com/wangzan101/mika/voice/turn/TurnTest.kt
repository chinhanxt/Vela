package com.wangzan101.mika.voice.turn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnTest {
    // ---------- does a sentence sound finished ----------

    @Test fun `a sentence that needs another word is open`() {
        listOf("Gọi cho", "tôi muốn", "nhắn con là", "ừm", "đặt xe đến", "giúp tôi", "số 0912", "mở nhạc rồi", "").forEach {
            assertEquals(it, Ending.Open, SentenceEnd.of(it))
        }
    }

    @Test fun `requests and questions that end politely are closed`() {
        listOf("Gọi cho con gái nhé", "hôm nay có mưa không", "mở nhạc lên đi", "tìm bài hát này giúp tôi", "xong rồi", "Mấy giờ rồi?", "bây giờ là mấy giờ rồi").forEach {
            assertEquals(it, Ending.Closed, SentenceEnd.of(it))
        }
    }

    @Test fun `commands that end on their direction and one-word answers are closed`() {
        listOf("dừng lại", "tăng âm lượng lên", "bật đèn pin lên", "kéo xuống", "có", "vâng", "dạ", "ừ", "đồng ý", "Ok").forEach {
            assertEquals(it, Ending.Closed, SentenceEnd.of(it))
        }
        listOf("tôi có", "lại", "gọi lại cho", "vệ tinh nhận cuộc gọi và sau đó phản lại xuống").forEach { assertTrue(it, SentenceEnd.of(it) != Ending.Closed) }
    }

    @Test fun `a family word after a verb of calling names a person`() {
        assertEquals(Ending.Plain, SentenceEnd.of("gọi cho con"))
        assertEquals(Ending.Plain, SentenceEnd.of("số 0912345678"))
    }

    // ---------- when a turn is over ----------

    /** Plays [script] (true = voice) as 40 ms readings and gives the moment the judge ended the turn, or null. */
    private class Talk(val judge: TurnJudge) {
        var now = 0L
        var ended: Long? = null
        fun voice(ms: Long, level: Float = .4f) = play(ms, level, .95f)
        fun quiet(ms: Long) = play(ms, .01f, .02f)
        fun play(ms: Long, level: Float, chance: Float) {
            repeat((ms / 40).toInt()) {
                now += 40
                judge.sound(level, chance, now)
                if (ended == null && judge.check(now) == TurnJudge.Verdict.Finished) ended = now
            }
        }
    }

    private fun talk(pace: SpeakingPace = SpeakingPace(), settles: (String) -> Boolean = { false }) = Talk(TurnJudge(0, pace, 8_000, settles))

    @Test fun `a hesitation after an unfinished sentence is waited out`() {
        val t = talk()
        t.voice(900); t.judge.words(t.now, "gọi cho"); t.quiet(1_600)
        assertEquals(null, t.ended)
        t.voice(600); t.judge.words(t.now, "gọi cho con gái nhé"); t.quiet(1_500)
        assertTrue(t.ended!! > 3_000)
    }

    @Test fun `a finished request is taken sooner than an open one`() {
        fun wait(words: String): Long { val t = talk(); t.voice(1_000); t.judge.words(t.now, words); val end = t.now; t.quiet(4_000); return t.ended!! - end }
        assertTrue(wait("mở nhạc đi") < wait("mở nhạc trữ tình"))
        assertTrue(wait("mở nhạc trữ tình") < wait("mở nhạc của"))
        assertTrue(wait("mở nhạc đi") <= 900)
    }

    @Test fun `an answer to the question ends the turn at once`() {
        val t = talk(settles = { it == "đồng ý" })
        t.voice(600); t.judge.words(t.now, "đồng ý"); val end = t.now; t.quiet(2_000)
        assertTrue(t.ended!! - end <= 520)
    }

    @Test fun `words written down during the pause do not stretch it`() {
        val t = talk(settles = { it == "đồng ý" })
        t.voice(600); val end = t.now; t.quiet(360)
        t.judge.words(t.now, "đồng ý", late = true); t.quiet(2_000)
        assertTrue("ended ${t.ended!! - end} ms after the voice", t.ended!! - end <= 520)
    }

    @Test fun `a closed sentence written down in the pause ends sooner than no words at all`() {
        fun wait(words: String?): Long {
            val t = talk(); t.voice(1_000); val end = t.now; t.quiet(360)
            if (words != null) t.judge.words(t.now, words, late = true)
            t.quiet(3_000); return t.ended!! - end
        }
        assertTrue(wait("mở nhạc đi") < wait(null))
    }

    @Test fun `knocks and fans are not speech however loud`() {
        val t = talk()
        repeat(6) { t.play(80, .9f, .9f); t.quiet(400) }
        t.play(2_000, .8f, .05f)
        assertFalse(t.judge.heard)
    }

    @Test fun `a distant television does not keep the turn open`() {
        val t = talk()
        t.voice(1_200, level = .6f); val end = t.now
        t.play(4_000, .02f, .9f)
        assertTrue(t.ended!! - end < 1_500)
    }

    @Test fun `someone far away does not begin a turn, but a person who speaks softly gets in soon`() {
        val pace = SpeakingPace(loudness = .5f)
        val t = talk(pace)
        t.play(3_000, .03f, .95f)
        assertFalse(t.judge.heard)
        assertTrue(t.judge.ignoredSomeone)
        pace.missedVoice()
        val again = talk(pace)
        again.play(1_000, .03f, .95f)
        assertTrue(again.judge.heard)
    }

    @Test fun `silence from the start gives up`() {
        val t = talk(); t.quiet(8_000)
        assertEquals(TurnJudge.Verdict.Nobody, t.judge.check(t.now))
    }

    @Test fun `a slow speaker is given more time after the first long pause`() {
        val pace = SpeakingPace()
        val before = pace.waitMs
        repeat(3) { pace.pausedFor(1_400) }
        assertTrue(pace.waitMs > before + 300)
        repeat(60) { pace.pausedFor(260) }
        assertTrue(pace.waitMs < before)
    }

    // ---------- own voice ----------

    @Test fun `own words coming back are echo, a person's are not`() {
        val own = "Tôi sẽ gọi cho chị Lan. Nói đồng ý để tôi làm, hoặc nói không để bỏ qua."
        assertTrue(EchoGuard.isEcho("toi se goi cho chi lan", own))
        assertTrue(EchoGuard.isEcho("nói đồng y để tôi làm hoặc nói không", own))
        assertFalse(EchoGuard.isEcho("khoan gọi cho thằng Tuấn trước đã", own))
        assertFalse(EchoGuard.isEcho("dừng lại", own))
    }

    // ---------- Smart Turn ----------

    /** Plays [script] up to the first pause of [pauseMs] and asks Smart Turn as the app does; gives the judge. */
    private fun pausedAfter(words: String?, voiceMs: Long = 1_000, pauseMs: Long = TurnJudge.END_CHECK_MS, settles: (String) -> Boolean = { false }): Talk {
        val t = talk(settles = settles)
        t.voice(voiceMs)
        if (words != null) t.judge.words(t.now, words, late = true)
        t.quiet(pauseMs)
        return t
    }

    @Test fun `smart turn says done so we stop early`() {
        val t = pausedAfter("bật đèn pin lên")
        assertTrue(t.judge.wantsEndCheck(t.now))
        t.judge.endChance(t.now, .8f)
        assertEquals(TurnJudge.SMART_DONE_MS, t.judge.patience())
        t.quiet(120)
        // over 250 ms after the last voice, not the 650 ms+ the words alone would wait
        assertTrue("ended ${t.ended}", t.ended != null && t.ended!! <= 1_000 + TurnJudge.SMART_DONE_MS + 80)
    }

    @Test fun `smart turn says not done so we wait longer`() {
        for (words in listOf("gọi cho", "gọi cho con", "bật đèn pin lên")) {
            val t = pausedAfter(words)
            assertTrue(t.judge.wantsEndCheck(t.now))
            t.judge.endChance(t.now, .1f)
            assertTrue(words, t.judge.patience() >= TurnJudge.OPEN_MIN_MS)
            t.quiet(1_200)
            assertEquals(words, null, t.ended)
        }
    }

    @Test fun `no smart turn keeps the old rules`() {
        for (words in listOf(null, "gọi cho", "gọi cho con", "bật đèn pin lên", "mấy giờ rồi")) {
            val old = pausedAfter(words)
            val asked = pausedAfter(words)
            // asked, but the model is missing or never answered
            assertTrue(asked.judge.wantsEndCheck(asked.now))
            assertEquals("$words", old.judge.patience(), asked.judge.patience())
            old.quiet(4_000); asked.quiet(4_000)
            assertEquals("$words", old.ended, asked.ended)
        }
    }

    @Test fun `a middling chance keeps the old rules`() {
        val old = pausedAfter("bật đèn pin lên")
        val t = pausedAfter("bật đèn pin lên")
        t.judge.wantsEndCheck(t.now)
        t.judge.endChance(t.now, .35f)
        assertEquals(old.judge.patience(), t.judge.patience())
    }

    @Test fun `new voice forgets the old chance`() {
        val old = pausedAfter("bật đèn pin lên")
        val t = pausedAfter("bật đèn pin lên")
        t.judge.wantsEndCheck(t.now)
        t.judge.endChance(t.now, .8f)
        t.voice(400)
        old.voice(400)
        assertEquals(old.judge.patience(), t.judge.patience())
    }

    @Test fun `an answer that comes after the voice resumed is dropped`() {
        val old = pausedAfter("bật đèn pin lên")
        val t = pausedAfter("bật đèn pin lên")
        t.judge.wantsEndCheck(t.now)
        t.voice(400); old.voice(400)
        t.judge.endChance(t.now, .9f)
        assertEquals(old.judge.patience(), t.judge.patience())
    }

    @Test fun `one check per pause`() {
        val t = talk()
        t.quiet(400)
        assertFalse("nobody spoke yet", t.judge.wantsEndCheck(t.now))
        t.voice(800)
        t.quiet(160)
        assertFalse("too early", t.judge.wantsEndCheck(t.now))
        t.quiet(40)
        assertTrue(t.judge.wantsEndCheck(t.now))
        assertFalse(t.judge.wantsEndCheck(t.now))
        t.quiet(400)
        assertFalse(t.judge.wantsEndCheck(t.now))
        t.voice(400)
        t.quiet(200)
        assertTrue("a new pause is asked about again", t.judge.wantsEndCheck(t.now))
    }

    @Test fun `a settling answer still wins`() {
        val t = pausedAfter("đồng ý", voiceMs = 600, settles = { it == "đồng ý" })
        t.judge.wantsEndCheck(t.now)
        t.judge.endChance(t.now, .1f)
        assertEquals(TurnJudge.SETTLED_MS, t.judge.patience())
    }

    @Test fun `words that plainly want more are not cut by a confident model`() {
        val old = pausedAfter("tôi muốn gọi cho")
        val t = pausedAfter("tôi muốn gọi cho")
        t.judge.wantsEndCheck(t.now)
        t.judge.endChance(t.now, .9f)
        assertEquals(old.judge.patience(), t.judge.patience())
        assertTrue(t.judge.patience() >= TurnJudge.OPEN_MIN_MS)
    }
}
