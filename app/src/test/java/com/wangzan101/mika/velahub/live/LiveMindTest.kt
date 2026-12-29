package com.wangzan101.mika.velahub.live

import com.wangzan101.mika.velahub.live.LiveMind.Do
import com.wangzan101.mika.velahub.orb.SpokenReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMindTest {
    @Test fun aCorrectionBeginsWithOne() {
        for (s in listOf("không phải Lan mà Hoa", "à không gọi cho Hoa cơ", "khoan gọi cho Hoa đi", "nhầm rồi cái khác", "ý tôi là mở Zalo", "không cái ở trên kia", "Không, mở Zalo đi", "thôi gọi cho Hoa đi")) assertTrue(s, SpokenReply.corrects(s))
        for (s in listOf("hôm nay trời không mưa", "không khí lạnh tràn về", "con ăn cơm chưa", "không biết nữa", "mẹ thôi không ăn đâu")) assertFalse(s, SpokenReply.corrects(s))
    }

    @Test fun onlyWordsForVelaEndTheWork() {
        var t = 0L
        val m = LiveMind { t }
        assertEquals(Do.Go, m.tick())
        m.voice()
        assertEquals(Do.Hold, m.tick())
        assertEquals(Do.Drop, m.words("dừng lại"))
        m.reset()
        m.voice()
        assertEquals(Do.Drop, m.words("Vela ơi mở Zalo đi"))
        m.reset()
        m.voice()
        assertEquals(Do.Hold, m.words("hôm nay trời mưa to"))
        t += 1_500
        assertEquals(Do.Go, m.tick())
    }

    @Test fun aTelevisionThatTalksOnDoesNotHoldTheWorkForEver() {
        var t = 0L
        val m = LiveMind { t }
        // a voice every half second for 10 s, never a word for Vela: held at most half of the time
        var held = 0
        repeat(20) { m.voice(); if (m.tick() == Do.Hold) held++; m.words("và bây giờ là dự báo thời tiết"); t += 500 }
        assertTrue("$held", held <= 10)
    }

    /** A television says "không phải…" in the middle of its talk all the time. */
    @Test fun aCorrectionCountsOnlyWhenItBeginsAShortSentence() {
        var t = 10_000L
        val m = LiveMind { t }
        m.heard(true); m.voice(); t += 800
        assertEquals(Do.Drop, m.words("à không, mở cài đặt cho mẹ đi"))
        m.reset(); t += 5_000
        m.heard(true); m.voice(); t += 700
        assertEquals(Do.Hold, m.words("không phải ai cũng biết rằng mùa này nước dâng rất cao ở miền tây"))
        // one voice without a pause for seconds, then the same words
        m.reset(); t += 5_000
        repeat(60) { m.heard(true); t += 100 }
        m.voice()
        assertEquals(Do.Hold, m.words("không phải cái này"))
        assertEquals("a word to stop always counts", Do.Drop, m.words("dừng lại"))
    }

    /** Over Vela's own voice nobody can tell where a sentence began: there it only has to be short. */
    @Test fun overVelasVoiceACorrectionOnlyHasToBeShort() {
        val m = LiveMind { 10_000L }
        assertEquals(Do.Drop, m.over("à không, mở cài đặt cho mẹ đi"))
        assertEquals(Do.Drop, m.over("dừng lại"))
        assertEquals(Do.Go, m.over("không phải ai cũng biết rằng mùa này nước dâng rất cao ở miền tây"))
        assertEquals(Do.Go, m.over("và bây giờ là bản tin"))
    }
}
