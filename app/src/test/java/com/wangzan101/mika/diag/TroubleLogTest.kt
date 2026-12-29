package com.wangzan101.mika.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TroubleLogTest {
    @Test fun nothingPrivateIsWrittenDown() {
        assertEquals("Gọi ••• cho", TroubleRules.mask("Gọi 0912345678 cho"))
        assertEquals("Gọi ••• cho", TroubleRules.mask("Gọi 0912 345 678 cho"))
        assertEquals("nhan_tin", TroubleRules.what("nhan_tin", mapOf("ten" to "Lan", "noi_dung" to "mẹ khỏe")))
        assertEquals("thao_tac: mở Đồng hồ; bấm", TroubleRules.what("thao_tac", mapOf("buoc" to "mở Đồng hồ; bấm Hẹn giờ")))
        assertEquals("thao_tac: gõ; enter", TroubleRules.what("thao_tac", mapOf("buoc" to "gõ Nguyễn Thị Lan vào ô Tên; enter")))
        assertEquals("thao_tac: gõ", TroubleRules.what("thao_tac", mapOf("buoc" to "gõ thêm con về rồi")))
    }

    /** What stood on the screen may be somebody's chat: only the reason is kept, not the list behind it. */
    @Test fun theScreenIsNotCopied() =
        assertEquals("không thấy nút cần bấm", TroubleRules.why("Đã làm: mở Zalo. CHƯA XONG: không thấy «Gửi». Cả trang này chỉ có: Lan | mẹ ơi con về rồi. Zalo đang mở. Đang hiện: Lan | Hoa"))

    @Test fun theBookStaysShort() {
        val day = 86_400_000L
        val all = (1..300).map { Trouble(it * 1_000L, "lenh", "a", "b") } + Trouble(-20 * day, "lenh", "cũ", "")
        val kept = TroubleRules.keep(all, 300_000L)
        assertEquals(200, kept.size)
        assertTrue(kept.none { it.what == "cũ" })
        assertEquals(300_000L, kept.maxOf { it.at })
    }

    @Test fun aReasonNeverCarriesNamesOrDrafts() {
        for (told in listOf("CHƯA XONG: ô này đang có sẵn chữ «mẹ nhớ con lắm»", "Chưa biết Lan là ai: Hoa, Minh.", "CHƯA XONG: bấm «Chị Lan» không được", "Không có ai tên «Lan». Hỏi người dùng có phải Loan không")) {
            val why = TroubleRules.why(told)
            assertTrue(why, listOf("Lan", "Hoa", "Minh", "nhớ", "Loan").none { it in why } && why.isNotBlank())
        }
        assertEquals("quá giờ", TroubleRules.why("QUÁ GIỜ, không chắc đã xong."))
    }
}
