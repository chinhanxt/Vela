package com.wangzan101.mika.velahub.family

import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyRequestsTest {
    @Test fun onlyMessagesForVela() {
        assertEquals("mẹ thế nào", FamilyRequests.forVela("Vela ơi, mẹ thế nào"))
        assertEquals("nhắc mẹ uống thuốc", FamilyRequests.forVela("nhờ Vela nhắc mẹ uống thuốc"))
        assertNull(FamilyRequests.forVela("mẹ ơi con về muộn"))
        assertNull(FamilyRequests.forVela("hôm nay Vela có chạy không"))
    }

    @Test fun senderOfAChatOrAGroup() {
        assertEquals("Lan" to "Vela ơi mẹ thế nào", FamilyRequests.sender("Lan", "Vela ơi mẹ thế nào"))
        assertEquals("Tuấn" to "Vela ơi gọi video cho con", FamilyRequests.sender("Gia đình", "Tuấn: Vela ơi gọi video cho con"))
    }

    @Test fun whatIsAsked() {
        assertEquals(FamilyAsk.Status, FamilyRequests.parse("mẹ hôm nay thế nào"))
        assertEquals(FamilyAsk.Status, FamilyRequests.parse("bố có khoẻ không"))
        assertEquals(FamilyAsk.Where, FamilyRequests.parse("mẹ đang ở đâu"))
        assertEquals(FamilyAsk.Relay("con về muộn, mẹ ăn cơm trước"), FamilyRequests.parse("nói với mẹ là con về muộn, mẹ ăn cơm trước"))
        assertEquals(FamilyAsk.CallBack(video = true), FamilyRequests.parse("gọi video cho con"))
        assertEquals(FamilyAsk.CallBack(video = false), FamilyRequests.parse("gọi lại cho con nhé"))
        assertEquals(FamilyAsk.Help, FamilyRequests.parse(""))
        assertEquals(FamilyAsk.Do("nhắc tôi uống thuốc huyết áp lúc 8 giờ tối"), FamilyRequests.parse("nhắc mẹ uống thuốc huyết áp lúc 8 giờ tối nhé"))
        assertEquals(FamilyAsk.Do("bật wifi"), FamilyRequests.parse("bật wifi cho mẹ"))
    }

    @Test fun remindersBecomeAlarmsOnTheParentsPhone() {
        val i = VietnameseReflexClassifier.classify("nhắc tôi uống thuốc huyết áp lúc 8 giờ tối")
        assertEquals(ReflexIntent.MedicineRemind(20, 0, "thuốc huyết áp"), i)
        assertTrue(FamilyRequests.allowed(i!!))
        // what a child writes: "Vela ơi nhắc mẹ uống thuốc …" becomes a medicine reminder that asks back
        val ask = FamilyRequests.parse("Vela ơi nhắc mẹ uống thuốc tiểu đường lúc 7 giờ sáng")
        val j = VietnameseReflexClassifier.classify((ask as FamilyAsk.Do).sentence)
        assertEquals(ReflexIntent.MedicineRemind(7, 0, "thuốc tiểu đường"), j)
        assertTrue(FamilyRequests.allowed(j!!))
        assertTrue(FamilyRequests.allowed(ReflexIntent.MedicineList))
        assertFalse(FamilyRequests.allowed(ReflexIntent.MedicineStop))
        val alarm = VietnameseReflexClassifier.classify("nhắc tôi đi chợ lúc 8 giờ sáng")
        assertTrue("$alarm", alarm is ReflexIntent.SetAlarm && FamilyRequests.allowed(alarm))
    }

    @Test fun nothingRiskyFromAfar() {
        assertFalse(FamilyRequests.allowed(ReflexIntent.ZaloSend("Hoa", "chuyển tiền")))
        assertFalse(FamilyRequests.allowed(ReflexIntent.QuickCall("0901234567")))
        assertFalse(FamilyRequests.allowed(ReflexIntent.ScamGuard(false)))
        assertFalse(FamilyRequests.allowed(ReflexIntent.ComposeSms("x", "y")))
    }

    @Test fun report() {
        val r = FamilyReport.text("Mẹ", 15, 64, false,
            listOf(FamilyEvent(0, "scam", "tin nhắn giả ngân hàng"), FamilyEvent(0, "look", "hoá đơn tiền điện")), { "9:00" })
        assertTrue(r, r.contains("Dùng điện thoại lần cuối 15 phút trước"))
        assertTrue(r, r.contains("Pin 64%."))
        assertTrue(r, r.contains("Không có cú ngã"))
        assertTrue(r, r.contains("Vela đã cảnh báo lừa đảo: tin nhắn giả ngân hàng (9:00)"))
    }

    @Test fun aPartOfTheNameIsAStranger() {
        assertTrue(FamilyRequests.samePerson("Trần Lan", "lan trần"))
        assertFalse(FamilyRequests.samePerson("Lan", "Con gái Lan"))
        assertFalse(FamilyRequests.samePerson("Trần Lan Shop", "Trần Lan"))
        assertFalse(FamilyRequests.samePerson("", ""))
    }

    /** Vela's answers appear in the same chat: reading one as a request would make it answer itself for ever. */
    @Test fun velasOwnAnswersAreNotRequests() {
        for (s in listOf("Vela báo về Mẹ:\n• Pin 36%.", "Vela đã đọc cho Mẹ nghe: \"con về muộn\"", "Vela đã làm trên máy Mẹ: đã đặt nhắc", FamilyRequests.HELP,
            "Vela chưa làm được: \"x\".")) assertNull(s, FamilyRequests.forVela(s))
    }

    @Test fun newRowsInAnOpenChat() {
        val a = "chào mẹ"; val b = "Vela ơi nói với mẹ là con về muộn"
        assertEquals(listOf(b), FamilyRequests.arrived(listOf("x", a), listOf("x", a, b)))
        // scrolled by the new row, the same request sent twice
        assertEquals(listOf(b), FamilyRequests.arrived(listOf("x", a, b), listOf(a, b, b)))
        // the keyboard opens and closes
        assertEquals(emptyList<String>(), FamilyRequests.arrived(listOf("x", a, b), listOf(a, b)))
        assertEquals(emptyList<String>(), FamilyRequests.arrived(listOf(a, b), listOf("x", a, b)))
        assertEquals(emptyList<String>(), FamilyRequests.arrived(emptyList(), listOf(a, b)))
        assertEquals(emptyList<String>(), FamilyRequests.arrived(listOf("cũ"), listOf(a, b)))
    }

    /** "Vela ơi, mẹ gọi tầm bậy…" is something to say to the parent: read out, not answered with "chưa làm được". */
    @Test fun whatIsNoOrderIsReadOut() {
        for (s in listOf("mẹ gọi tầm bậy con báo công an đấy", "con thương mẹ lắm", "chiều nay con về trễ")) assertFalse(s, FamilyRequests.soundsLikeWork(s))
        for (s in listOf("chuyển tiền cho con", "mở tivi", "gửi ảnh cho con", "Xoá hết tin nhắn")) assertTrue(s, FamilyRequests.soundsLikeWork(s))
    }

    @Test fun aChildCanMakeThePhoneRing() {
        for (t in listOf("reo lên", "reo chuông giùm con", "điện thoại mẹ đâu rồi", "tìm điện thoại", "kêu lên đi")) org.junit.Assert.assertEquals(t, FamilyAsk.Ring, FamilyRequests.parse(t))
        for (t in listOf("mẹ đang ở đâu", "mẹ thế nào", "nhắc mẹ sạc điện thoại", "kêu mẹ uống thuốc đi", "kêu ba gọi lại cho con", "con gọi điện thoại mẹ đâu có nghe")) org.junit.Assert.assertNotEquals(t, FamilyAsk.Ring, FamilyRequests.parse(t))
    }
}
