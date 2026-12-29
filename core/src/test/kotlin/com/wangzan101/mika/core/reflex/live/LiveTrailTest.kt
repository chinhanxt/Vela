package com.wangzan101.mika.core.reflex.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveTrailTest {
    private var t = 0L
    private val trail = LiveTrail { t }

    @Test fun workGoesOnWhereItStopped() {
        val row = listOf(LiveStep.Open("Shopee"), LiveStep.Tap("Tìm kiếm"), LiveStep.Type("nồi cơm"), LiveStep.Enter)
        trail.stopped(row, 2, "com.shopee.vn")
        assertEquals(row.drop(2), trail.left()!!.steps)
        t += 10 * 60_000 + 1
        assertNull(trail.left())
        trail.stopped(row, 4, "com.shopee.vn")
        assertNull("nothing is left of it", trail.left())
    }

    @Test fun theAppBeforeIsRemembered() {
        trail.leaving("com.zing.zalo")
        trail.leaving("com.android.chrome")
        trail.leaving("com.android.chrome")
        assertEquals("com.android.chrome", trail.before("com.shopee.vn")!!.app)
        assertEquals("com.zing.zalo", trail.before("com.android.chrome")!!.app)
        assertNull(LiveTrail { 0 }.before(null))
    }

    @Test fun theWordsForIt() {
        for (s in listOf("làm tiếp", "làm tiếp đi", "tiếp tục đi")) assertEquals(listOf<LiveStep>(LiveStep.GoOn), LiveSteps.parse(s))
        for (s in listOf("chỗ lúc nãy", "quay lại chỗ lúc nãy")) assertEquals(listOf<LiveStep>(LiveStep.Before), LiveSteps.parse(s))
        assertEquals(listOf<LiveStep>(LiveStep.Back), LiveSteps.parse("quay lại"))
    }
}
