package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClosingParticlesTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)

    @Test fun ordersKeepTheirMeaningWithAParticle() {
        for (s in listOf("tắt đèn pin đi", "tắt đèn pin đi con", "tắt đèn pin coi", "tắt đèn pin đi Vela ơi.", "tắt đèn pin luôn đi")) {
            assertEquals(s, ReflexIntent.SetTorch(enable = false), c(s))
        }
        assertEquals(c("tắt wifi"), c("tắt wifi đi"))
        assertEquals(c("mở zalo"), c("mở zalo đi con"))
        assertEquals(c("tăng âm lượng"), c("tăng âm lượng đi"))
        assertEquals(ReflexIntent.MedicineTaken, c("uống thuốc rồi con"))
    }

    @Test fun goingIsNotAParticle() {
        assertNull(c("mấy giờ xe đi"))
        assertNull(c("bác muốn đi"))
        assertNull(c("kể chuyện vui đi"))
        assertEquals(c("chỉ đường đi chợ bến thành"), c("chỉ đường đi chợ bến thành"))
    }
}
