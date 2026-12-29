package com.wangzan101.mika.core.reflex.live

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendPauseTest {
    @Test fun theMessageGoesOnlyAfterTheWholePause() = runTest {
        val shown = ArrayList<Int>()
        assertTrue(SendPause.run(3, { shown += it }, {}, { true }))
        assertEquals(listOf(3, 2, 1), shown)
    }

    @Test fun aDarkScreenKeepsTheMessageBack() = runTest {
        var left = 2
        assertFalse(SendPause.run(3, {}, { left-- }, { left > 0 }))
        // also when it goes dark in the very last moment
        left = 3
        assertFalse(SendPause.run(3, {}, { left-- }, { left > 0 }))
    }

    @Test fun itSaysHowToStopIt() {
        assertEquals("Gửi cho Lan sau 3 giây. Nói «khoan» để dừng.", SendPause.line("Lan", 3))
        assertEquals("Gửi sau 1 giây. Nói «khoan» để dừng.", SendPause.line(null, 1))
        assertEquals("Gửi sau 2 giây. Bấm Dừng để dừng.", SendPause.line(null, 2, ears = false))
    }
}
