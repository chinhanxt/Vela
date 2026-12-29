package com.wangzan101.mika.core.reflex.live

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLimitsTest {
    @Test fun theSameCallAgainAndAgainIsStopped() {
        val l = LiveLimits()
        l.begin()
        repeat(2) { assertNull(l.note("xem_man_hinh", "{}")) }
        assertFalse(l.note("xem_man_hinh", "{}")!!.refuse)
        l.note("xem_man_hinh", "{}")
        assertTrue(l.note("xem_man_hinh", "{}")!!.refuse)
        // something else in between is no loop broken: the same one still counts
        assertNull(l.note("thao_tac", "{\"buoc\":\"bấm A\"}"))
        assertTrue(l.note("xem_man_hinh", "{}")!!.refuse)
    }

    /** "To lên" said five times by the person is five sentences, not a loop. */
    @Test fun everySentenceBeginsAnew() {
        val l = LiveLimits()
        repeat(6) { l.begin(); assertNull(l.note("dieu_khien", "to_len")) }
    }

    @Test fun nothingRunsForEver() {
        assertEquals(20_000L, LiveLimits.ms("thao_tac"))
        assertEquals(20_000L, LiveLimits.ms("chup_anh"))
        assertEquals(18_000L, LiveLimits.ms("gui_tin"))
        assertEquals(8_000L, LiveLimits.ms("xem_thong_tin"))
    }

    @Test fun whatShouldAppearIsHandedOver() = assertEquals(
        LiveAction.Hands(listOf(LiveStep.Tap("Hẹn giờ")), "Bắt đầu"),
        LiveCommands.action("thao_tac", buildJsonObject { put("buoc", "bấm Hẹn giờ"); put("mong_doi", "Bắt đầu") }),
    )
}
