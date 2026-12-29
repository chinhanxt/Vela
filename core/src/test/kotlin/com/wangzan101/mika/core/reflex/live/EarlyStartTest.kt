package com.wangzan101.mika.core.reflex.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EarlyStartTest {
    private val known = { n: String -> mapOf("zalo" to "com.zing.zalo", "may anh" to "cam", "cai dat" to "com.android.settings", "ban do" to "maps")[LiveSteps.fold(n)] }

    @Test fun theAppIsOpenedOnlyWhenItsNameIsComplete() {
        assertEquals("com.zing.zalo", EarlyStart.app("Vela ơi mở Zalo nhắn", false, known))
        assertEquals("com.zing.zalo", EarlyStart.app("mở Zalo", true, known))
        assertEquals("maps", EarlyStart.app("mở ứng dụng bản đồ cho", false, known))
        for (s in listOf("mở Zalo", "mở máy", "mở bản")) assertNull(s, EarlyStart.app(s, false, known))
        for (s in listOf("đừng mở Zalo nữa", "hôm nay mở Zalo chưa", "mở cài đặt wifi", "mở nhạc")) assertNull(s, EarlyStart.app(s, true, known))
    }

    @Test fun otherSentencesAreNotReadAnyFurther() {
        assertEquals(true, EarlyStart.mayBe("Vela ơi"))
        assertEquals(true, EarlyStart.mayBe("mở"))
        assertEquals(false, EarlyStart.mayBe("gọi cho con"))
    }
}
