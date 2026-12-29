package com.wangzan101.mika.core.reflex.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecitalTest {
    @Test fun aStoryIsReadInSentencesAndGoesOnWhereItStopped() {
        val r = Recital.of("Cây khế", "Ngày xưa có hai anh em. Người anh tham lam.\nNgười em hiền lành.")
        assertEquals(3, r.parts.size)
        assertEquals(listOf("Người anh tham lam.", "Người em hiền lành."), r.again(stoppedAt = 2).left())
        assertEquals(0, r.again(0).from)
        assertTrue(r.again(9).left().isNotEmpty())
    }

    @Test fun aStoryIsFoundByItsName() {
        val all = listOf("Cây khế", "Sự tích trầu cau", "Cây tre trăm đốt")
        assertEquals("Cây khế", Recital.pick("truyện cây khế", all))
        assertEquals("Sự tích trầu cau", Recital.pick("trầu cau", all))
        assertEquals("Cây tre trăm đốt", Recital.pick("cây tre", all))
        assertNull(Recital.pick("chuyện gì cũng được", all))
        assertNull(Recital.pick("cây", all))
    }
}
