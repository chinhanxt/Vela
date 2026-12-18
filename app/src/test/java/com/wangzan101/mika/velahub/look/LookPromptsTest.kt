package com.wangzan101.mika.velahub.look

import com.wangzan101.mika.core.reflex.LookMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LookPromptsTest {
    @Test fun parsesJsonEvenInsideFences() {
        val a = LookPrompts.parse("```json\n{\"risk\":\"danger\",\"title\":\"Giấy triệu tập giả\",\"spoken\":\"Cẩn thận, **đây** là giấy giả.\",\"key_text\":\"chuyển 5 triệu\"}\n```")
        assertEquals(LookRisk.Danger, a.risk)
        assertEquals("Giấy triệu tập giả", a.title)
        assertEquals("Cẩn thận, đây là giấy giả.", a.spoken)
        assertEquals("chuyển 5 triệu", a.keyText)
    }

    @Test fun plainTextIsKeptAsCautious() {
        val a = LookPrompts.parse("Đây là hộp thuốc Paracetamol.")
        assertEquals(LookRisk.Caution, a.risk)
        assertEquals("Đây là hộp thuốc Paracetamol.", a.spoken)
    }

    @Test fun everyModeHasInstructionsAndTodayIsSpoken() {
        for (m in LookMode.entries) {
            val s = LookPrompts.system(m, LocalDate.of(2026, 12, 18))
            assertTrue(m.name, s.contains("ngày 18 tháng 12 năm 2026"))
            assertTrue(m.name, s.contains("\"spoken\""))
        }
        assertTrue(LookPrompts.system(LookMode.Document).contains("tài khoản cá nhân"))
        assertTrue(LookPrompts.firstQuestion(LookMode.Medicine, "").contains("thuốc này"))
    }
}
