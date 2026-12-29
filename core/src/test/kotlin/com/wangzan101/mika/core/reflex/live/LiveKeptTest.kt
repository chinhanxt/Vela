package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.reflex.ReflexIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveKeptTest {
    @Test fun aMedicineTakenIsWrittenDownWhateverWasAnswered() {
        assertEquals(ReflexIntent.MedicineTaken, LiveKept.forgotten("Mẹ uống thuốc rồi nha con", "Dạ con đã ghi lại rồi mẹ nhé!"))
        assertEquals(ReflexIntent.MedicineTaken, LiveKept.forgotten("Mẹ uống thuốc rồi nha con.", "Vâng ạ, con biết rồi ạ!"))
        assertNull(LiveKept.forgotten("Hôm nay bác uống thuốc chưa", "Dạ, con chưa thấy ghi ạ."))
        assertNull(LiveKept.forgotten("Bác chưa uống thuốc", "Dạ, bác uống đi ạ."))
    }

    @Test fun aReminderOnlyPromisedIsSet() {
        assertEquals(ReflexIntent.MedicineRemind(20, 0, "thuốc huyết áp"), LiveKept.forgotten("Nhắc bác uống thuốc huyết áp lúc tám giờ tối", "Dạ, con sẽ nhắc bác lúc tám giờ tối ạ."))
        assertTrue(LiveKept.forgotten("Đặt báo thức sáu giờ sáng", "Con đặt báo thức xong rồi ạ.") is ReflexIntent.SetAlarm)
        // still asking: nothing is set behind the person's back
        assertNull(LiveKept.forgotten("Nhắc bác uống thuốc huyết áp lúc tám giờ tối", "Bác muốn con nhắc mỗi ngày hay chỉ hôm nay ạ?"))
    }

    @Test fun nothingElseIsDoneBehindTheModelsBack() {
        for (s in listOf("Gọi cho con gái", "Mở Zalo", "Bật đèn pin lên", "Trời hôm nay đẹp quá")) assertNull(s, LiveKept.forgotten(s, "Dạ con đã đặt xong rồi ạ."))
    }
}
