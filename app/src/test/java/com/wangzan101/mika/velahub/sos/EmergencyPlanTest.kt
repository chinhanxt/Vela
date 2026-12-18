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
        assertTrue(m, m.contains("Người nhà của bạn cần giúp đỡ gấp"))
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
}
