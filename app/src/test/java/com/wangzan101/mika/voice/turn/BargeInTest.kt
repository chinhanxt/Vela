package com.wangzan101.mika.voice.turn

import com.wangzan101.mika.velahub.orb.SpokenRest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vela is only cut off by a person's words, and what was cut off is said after all. */
class BargeInTest {
    private val own = "Hết 135 nghìn đồng, thối lại 65 nghìn đồng. Bác nhớ đếm lại tiền rồi hãy cất vào ví nhé."
    private fun person(heard: String, answer: (String) -> Boolean = { false }) = EchoGuard.personSpoke(heard, own, answer)
    private val stop = { s: String -> s.trim() in setOf("dừng", "dừng lại", "thôi") }

    @Test fun itsOwnVoiceAndNoiseDoNotStopIt() {
        assertFalse(person(""))
        assertFalse(person("bác nhớ đếm lại tiền"))
        assertFalse(person("nhớ đếm lại tiền rồi hay cất vào vi nhé"))
        assertFalse(person("ờ"))
        assertFalse(person("ờ ừm"))
        assertFalse(person("ờ ừm hừm"))
        // one word of its own misheard among others
        assertFalse(person("bác nhớ đến lại tiền rồi"))
    }

    @Test fun aPersonDoes() {
        assertTrue(person("mai trời có mưa không"))
        assertTrue(person("dừng lại", stop))
        assertTrue(person("thôi", stop))
        // right behind its own words
        assertTrue(person("bác nhớ đếm dừng lại", stop))
        assertTrue(person("đếm lại tiền gọi cho con giúp tui"))
    }

    @Test fun aWordOfItsOwnIsNoAnswer() {
        assertFalse(EchoGuard.personSpoke("chụp", "Bác nói chụp khi đã để ngay ngắn nhé") { it == "chụp" })
        assertTrue(EchoGuard.personSpoke("chụp đi", "Bác đưa hộp thuốc vào giữa khung nhé") { it == "chụp đi" })
    }

    @Test fun theRestIsSaid() {
        val three = listOf("Hôm nay trời nắng nhẹ, bác đi bộ được.", "Buổi chiều có thể mưa.", "Bác nhớ mang theo áo mưa nhé.")
        assertEquals(three, SpokenRest.after(three, 0))
        assertEquals(three, SpokenRest.after(three, 1_500))
        assertEquals(three.drop(1), SpokenRest.after(three, 4_500))
        assertEquals(emptyList<String>(), SpokenRest.after(three, 60_000))
    }
}
