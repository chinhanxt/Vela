package com.wangzan101.mika.core.safety.callscam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StrangerCallTest {
    @Test fun nobodyIsCalledAStrangerByGuess() {
        assertEquals(Caller.Stranger, StrangerCall.judge("0912 345 678", null, null))
        assertEquals(Caller.Stranger, StrangerCall.judge("+84 912 345 678", null, false))
        assertEquals(Caller.Stranger, StrangerCall.judge(null, "0912345678", false))
        assertEquals(Caller.Stranger, StrangerCall.judge("Không xác định", null, null))
        assertEquals(Caller.Known, StrangerCall.judge("Lan", "0912345678", true))
        assertEquals(Caller.Known, StrangerCall.judge("Lan", null, null))
        // Vela may not look into the contacts: then it does not know, and says nothing
        assertEquals(Caller.Unsure, StrangerCall.judge(null, "0912345678", null))
        assertEquals(Caller.Unsure, StrangerCall.judge(null, null, null))
        assertEquals(Caller.Unsure, StrangerCall.judge("", null, false))
    }

    @Test fun whatIsSaid() {
        assertNull(StrangerCall.line(Caller.Unsure, null))
        assertNull(StrangerCall.line(Caller.Known, null))
        assertEquals("Số này không có trong danh bạ. Bác cẩn thận nhé.", StrangerCall.line(Caller.Stranger, null))
        assertEquals("Số này không có trong danh bạ, nhà mạng ghi là quảng cáo. Bác cẩn thận nhé.", StrangerCall.line(Caller.Stranger, "quảng cáo"))
    }
}
