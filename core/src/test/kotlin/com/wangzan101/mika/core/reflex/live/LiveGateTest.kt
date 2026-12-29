package com.wangzan101.mika.core.reflex.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGateTest {
    private val g = LiveGate(20)
    private fun b(n: Int) = ShortArray(4) { n.toShort() }
    private fun send(n: Int, voice: Float) = g.pass(b(n), voice).map { it[0].toInt() }

    @Test fun theRoomIsSilenceForTheServer() = assertTrue((1..500).all { send(it, .1f) == listOf(0) })

    @Test fun aVoiceComesWithWhatWasJustBeforeIt() {
        (1..100).forEach { send(it, .1f) }
        assertEquals(listOf(0), send(101, .9f)); assertEquals(listOf(0), send(102, .9f))
        val first = send(103, .9f)
        assertEquals((83..103).toList(), first)
        assertEquals(listOf(104), send(104, .9f))
    }

    @Test fun aPauseInsideASentenceIsSentAsItWas() {
        repeat(10) { send(5, .9f) }
        assertTrue((1..40).all { send(7, .1f) == listOf(7) })
        repeat(10) { send(7, .1f) }
        assertEquals(listOf(0), send(7, .1f))
    }

    @Test fun aClickOpensNothing() { assertEquals(listOf(0), send(1, .9f)); assertEquals(listOf(0), send(2, .1f)) }

    @Test fun withoutADetectorEverythingGoes() = assertEquals(listOf(3), send(3, -1f))

    @Test fun sentencesNobodySaid() {
        listOf("Hãy subscribe cho kênh La La School Để không bỏ lỡ những video hấp dẫn", "Cảm ơn các bạn đã theo dõi và hẹn gặp lại", "Các bạn hãy đăng ký kênh nhé", "Vậy mà, vậy mà, vậy mà")
            .forEach { assertTrue(it, LivePhantom.isOne(it, 2_000)) }
        // hardly any voice was there at all, or far too little for so many words
        assertTrue(LivePhantom.isOne("Gọi cho con đi", 60))
        assertTrue(LivePhantom.isOne("Bác muốn mua đồ ăn ở ngoài chợ rồi về nấu cơm cho cả nhà", 300))
        listOf("Gọi điện thoại cho con giúp mẹ" to 1_500, "Ừ" to 200, "Mở YouTube bật cải lương cho mẹ nghe" to 1_600, "Đồng ý gửi đi con" to 900, "Theo dõi giùm bác tin bão" to 1_300, "Có có có" to 500)
            .forEach { (t, ms) -> assertFalse(t, LivePhantom.isOne(t, ms)) }
        assertFalse(LivePhantom.isOne("Hôm nay trời đẹp", null))
    }
}
