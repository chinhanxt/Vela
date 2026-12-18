package com.wangzan101.mika.velahub.zalo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaloTextTest {
    @Test
    fun namesMatchBySpokenWords() {
        assertTrue(ZaloText.sameName("Nguyễn Thị Lan", "lan"))
        assertTrue(ZaloText.sameName("Con Gái Yêu", "con gái"))
        assertTrue(ZaloText.sameName("Bố", "bố"))
        assertFalse(ZaloText.sameName("Lan Anh", "lan hương"))
        assertFalse(ZaloText.sameName("", "lan"))
    }

    @Test
    fun chatRowsSkipSystemChatsAndFindThePreview() {
        assertNull(ZaloText.row("Lịch Zalo\n\n18\n15:00 - Workshop"))
        assertNull(ZaloText.row("My Documents\nBạn: [File] a.pptx\nT5"))
        val r = ZaloText.row("Con Gái\n1 giờ\nTối nay con về ăn cơm\n2")!!
        assertEquals("Con Gái", r.name)
        assertEquals("Tối nay con về ăn cơm", r.preview)
        assertEquals("1 giờ", r.time)
    }

    @Test
    fun inboxIsSpokenWithWhoSentWhat() {
        val rows = listOfNotNull(ZaloText.row("Con Gái\n5 phút\nMẹ ăn cơm chưa"), ZaloText.row("Anh Hai\nHôm qua\nBạn: Ừ mai gặp"))
        assertEquals("Tin mới trên Zalo. Con Gái: Mẹ ăn cơm chưa. Anh Hai: bạn đã gửi, Ừ mai gặp.", ZaloText.spokenInbox(rows))
    }

    @Test
    fun chatMessagesDropTimesAndSizes() {
        val lines = ZaloText.messages(listOf("08:14 14/12/2026\n\n[Hình ảnh]\n08:14", "13:53 Hôm nay\n\n[File]\nlms.apk\napk • 68,0 MB", "Mẹ ăn cơm chưa\n19:02"))
        assertEquals(listOf("[Hình ảnh]", "[File] lms.apk", "Mẹ ăn cơm chưa"), lines)
        assertEquals("Tin gần nhất với Lan. một tệp đính kèm. Mẹ ăn cơm chưa.", ZaloText.spokenChat("Lan", lines.takeLast(2)))
        assertEquals("một đường link", ZaloText.sayable("xem https://abc.com/x nhé"))
    }
}
