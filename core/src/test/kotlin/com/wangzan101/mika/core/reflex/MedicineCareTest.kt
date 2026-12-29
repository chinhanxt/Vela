package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MedicineCareTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)

    @Test fun answersToTheQuestion() {
        for (s in listOf("uống rồi", "rồi", "Rồi con", "tôi uống rồi", "đã uống", "uống xong rồi", "có", "ừ", "vâng", "uống rùi", "xong rồi Vela", "uống dồi", "dzồi")) {
            assertEquals(s, MedReply.Taken, MedicineCare.reply(s))
        }
        for (s in listOf("chưa", "chưa uống", "tôi quên mất", "không", "hết thuốc rồi", "chưa con ơi")) {
            assertEquals(s, MedReply.NotYet, MedicineCare.reply(s))
        }
        for (s in listOf("lát nữa", "chút nữa uống", "chưa, lát nữa", "để ăn cơm xong", "đợi chút", "tí nữa nhé")) {
            assertEquals(s, MedReply.Later, MedicineCare.reply(s))
        }
        for (s in listOf("", "tôi đói quá", "trời hôm nay đẹp", "bác uống thuốc rồi chưa", "ai đó")) {
            assertEquals(s, MedReply.Unclear, MedicineCare.reply(s))
        }
    }

    @Test fun yesAndNoToTheOffer() {
        for (s in listOf("có", "có, nhắc tôi nhé", "ừ", "được", "ok con", "đồng ý", "nhắc giúp bác nhé", "đúng rồi")) assertEquals(s, true, MedicineCare.agrees(s))
        for (s in listOf("không", "thôi khỏi", "không cần đâu", "đừng nhắc tôi", "để sau")) assertEquals(s, false, MedicineCare.agrees(s))
        // the last: Vela's own question coming back from the loudspeaker
        for (s in listOf("", "thuốc này đắng quá", "nhắc bác uống thuốc huyết áp lúc tám giờ tối mỗi ngày nhé")) assertNull(s, MedicineCare.agrees(s))
    }

    @Test fun namesAndTimes() {
        assertEquals("thuốc huyết áp", MedicineCare.name("uống thuốc huyết áp"))
        assertEquals("thuốc", MedicineCare.name("uống thuốc"))
        assertEquals("thuốc", MedicineCare.name(null))
        assertEquals("thuốc tiểu đường", MedicineCare.name("tiểu đường"))
        assertEquals("8 giờ tối", MedicineCare.spoken(20, 0))
        assertEquals("7 giờ rưỡi sáng", MedicineCare.spoken(7, 30))
        assertEquals("12 giờ trưa", MedicineCare.spoken(12, 0))
        assertEquals("3 giờ 15 chiều", MedicineCare.spoken(15, 15))
        assertEquals("7 giờ sáng và 8 giờ tối", MedicineCare.spokenList(listOf(MedSlot(20, 0), MedSlot(7, 0))))
    }

    @Test fun dosesOnABoxBecomeTimes() {
        assertEquals(listOf(MedSlot(7, 0), MedSlot(20, 0)), MedicineCare.slots("Ngày uống 2 lần, sáng 1 viên, tối 1 viên"))
        assertEquals(listOf(MedSlot(7, 0), MedSlot(19, 0)), MedicineCare.slots("ngày 2 lần, mỗi lần 1 viên"))
        assertEquals(listOf(MedSlot(8, 0)), MedicineCare.slots("Ngày một lần"))
        assertEquals(listOf(MedSlot(7, 30), MedSlot(21, 0)), MedicineCare.slots("07:30, 21:00"))
        assertEquals(listOf(MedSlot(21, 0)), MedicineCare.slots("uống trước khi đi ngủ"))
        assertTrue(MedicineCare.slots("Hộp 10 vỉ x 10 viên").isEmpty())
        assertEquals(listOf(MedSlot(7, 0), MedSlot(20, 0)), MedicineCare.slots("8 giờ tối và 7 giờ sáng"))
        assertEquals(listOf(MedSlot(6, 30)), MedicineCare.slots("lúc 6 giờ rưỡi sáng"))
    }

    @Test fun voiceCommands() {
        assertEquals(ReflexIntent.MedicineRemind(20, 0, "thuốc huyết áp"), c("nhắc tôi uống thuốc huyết áp lúc 8 giờ tối"))
        assertEquals(ReflexIntent.MedicineRemind(7, 0, "thuốc"), c("7 giờ sáng nhắc tôi uống thuốc"))
        for (s in listOf("nhắc tôi uống thuốc này", "nhắc tôi uống thuốc", "Vela ơi nhắc tôi uống thuốc này nhé", "đặt lịch uống thuốc theo đơn này", "nhắc uống thuốc theo toa này")) {
            assertEquals(s, ReflexIntent.MedicineFromPhoto, c(s))
        }
        for (s in listOf("lịch uống thuốc của tôi", "tôi có những lịch uống thuốc nào", "mấy giờ tôi phải uống thuốc")) {
            assertEquals(s, ReflexIntent.MedicineList, c(s))
        }
        for (s in listOf("tắt nhắc uống thuốc", "xoá lịch uống thuốc", "huỷ nhắc thuốc đi", "thôi nhắc uống thuốc nữa")) {
            assertEquals(s, ReflexIntent.MedicineStop, c(s))
        }
        for (s in listOf("tôi uống thuốc rồi", "uống thuốc xong rồi", "bác vừa uống thuốc huyết áp rồi")) {
            assertEquals(s, ReflexIntent.MedicineTaken, c(s))
        }
        // still a photo question, a timer, or not ours
        assertTrue(c("thuốc này là thuốc gì") is ReflexIntent.LookHelp)
        assertEquals(ReflexIntent.SetTimer(30 * 60, "uống thuốc"), c("nhắc tôi uống thuốc sau 30 phút"))
        assertEquals(ReflexIntent.SetAlarm(6, 0), c("gọi tôi dậy lúc 6 giờ"))
        assertNull(c("uống thuốc gì để hết ho"))
    }
}
