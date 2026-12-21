package com.wangzan101.mika.velahub.family

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoticeHubTest {
    private fun pick(name: String?, vararg who: String) = NoticeHub.pick(who.toList(), name) { it }

    @Test fun theRightChatOrNone() {
        assertEquals("Trần Lan", pick("lan", "Trần Lan", "Nguyễn Hoa"))
        assertEquals("newest", "Nguyễn Hoa", pick(null, "Nguyễn Hoa", "Trần Lan"))
        // two different Lans: better to ask than to write to the wrong one
        assertNull(pick("lan", "Trần Lan", "Lê Lan"))
        assertEquals("Lê Lan", pick("lê lan", "Trần Lê Lan", "Lê Lan"))
        assertNull(pick("tuấn", "Trần Lan"))
    }
}
