package com.wangzan101.mika.velahub.sos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyPlanTest {
    @Test fun messageCarriesWhoWhatWhere() {
        val m = EmergencyPlan.message("Bà Lan", "bị ngã", SosPlace(10.7769, 106.7009, 12f), 41, "08:15")
        assertTrue(m, m.startsWith("KHẨN CẤP từ Vela: Bà Lan bị ngã, cần giúp ngay!"))
        assertTrue(m, m.contains("https://maps.google.com/?q=10.776900,106.700900"))
        assertTrue(m, m.contains("sai số khoảng 12 m"))
        assertTrue(m, m.contains("Pin điện thoại: 41%."))
        assertTrue(m, m.contains("Lúc 08:15"))
    }

    @Test fun messageWithoutLocationStillGoes() {
        val m = EmergencyPlan.message("", "", null, null, "23:00")
        assertTrue(m, m.contains("Người nhà của bạn đang gặp chuyện khẩn"))
        assertTrue(m, m.contains("Chưa lấy được vị trí."))
    }

    @Test fun callOrderDropsDuplicatesAndJunk() {
        val order = EmergencyPlan.callOrder(listOf(
            SosContact("Con trai", "+84 912 345 678"), SosContact("Con trai (2)", "0912345678"),
            SosContact("Sai", "12"), SosContact("Con gái", "0987-654-321"), SosContact("Cháu", "0901111222"), SosContact("Hàng xóm", "0903333444"),
        ))
        assertEquals(listOf("Con trai", "Con gái", "Cháu"), order.map { it.name })
        assertEquals("0987654321", order[1].phone)
    }

    @Test fun answeredNeedsTalkTime() {
        assertTrue(EmergencyPlan.answered(12))
        assertFalse(EmergencyPlan.answered(0))
        assertFalse(EmergencyPlan.answered(null))
    }

    @Test fun answersToTheQuestion() {
        for (s in listOf("không sao", "tôi không sao đâu", "có sao đâu", "không", "không cần", "tôi ổn", "thôi khỏi", "bình thường"))
            assertEquals(s, EmergencyPlan.Reply.Fine, EmergencyPlan.reply(s))
        for (s in listOf("có", "gọi đi", "gọi con đi", "cứu", "đau quá", "vâng", "tôi ngã rồi"))
            assertEquals(s, EmergencyPlan.Reply.Call, EmergencyPlan.reply(s))
        assertEquals(EmergencyPlan.Reply.Unclear, EmergencyPlan.reply("à"))
    }

    @Test fun afterAFallOnlyAClearAnswerCallsItOff() {
        for (s in listOf("không sao", "tôi không sao đâu", "tôi ổn", "bình thường")) assertEquals(s, EmergencyPlan.Reply.Fine, EmergencyPlan.replyAfterFall(s))
        for (s in listOf("không", "sao không", "khỏi", "à", "ừ", "vâng", "được", "thời gian", "khoe ảnh", "thôi")) assertEquals(s, EmergencyPlan.Reply.Unclear, EmergencyPlan.replyAfterFall(s))
        assertEquals(EmergencyPlan.Reply.Call, EmergencyPlan.replyAfterFall("đau quá"))
    }

    /** Vela at full volume hears itself: no piece of what it says may read as "I am fine". */
    @Test fun velasOwnQuestionNeverCallsItOff() {
        for (line in listOf(EmergencyPlan.FALL_LINE, EmergencyPlan.FALL_AGAIN)) {
            val w = line.split(' ')
            for (i in w.indices) for (j in i + 1..w.size) {
                val piece = w.subList(i, j).joinToString(" ")
                assertTrue(piece, EmergencyPlan.replyAfterFall(piece) != EmergencyPlan.Reply.Fine)
            }
        }
    }
}
