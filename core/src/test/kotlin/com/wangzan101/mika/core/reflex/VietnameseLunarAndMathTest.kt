package com.wangzan101.mika.core.reflex

import com.wangzan101.mika.core.agent.IntentGate
import com.wangzan101.mika.core.model.LeakedToolMarkup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class VietnameseLunarAndMathTest {

    @Test
    fun hoNgocDucSolarToLunarMatchesKnownVietnamDates() {
        assertEquals(
            VietnameseLunarAndMath.LunarDate(day = 1, month = 1, year = 2024, isLeapMonth = false),
            VietnameseLunarAndMath.solarToLunar(2024, 2, 10),
        )
        assertEquals(
            VietnameseLunarAndMath.LunarDate(day = 1, month = 1, year = 2025, isLeapMonth = false),
            VietnameseLunarAndMath.solarToLunar(2025, 1, 29),
        )
        // 2025 has a leap month 6 (tháng 6 nhuận)
        assertEquals(
            VietnameseLunarAndMath.LunarDate(day = 1, month = 6, year = 2025, isLeapMonth = true),
            VietnameseLunarAndMath.solarToLunar(2025, 7, 25),
        )
        assertEquals(
            VietnameseLunarAndMath.LunarDate(day = 1, month = 1, year = 2026, isLeapMonth = false),
            VietnameseLunarAndMath.solarToLunar(2026, 2, 17),
        )
        // Mid-Autumn Festival 2026 (15/8 Âm lịch)
        assertEquals(
            VietnameseLunarAndMath.LunarDate(day = 15, month = 8, year = 2026, isLeapMonth = false),
            VietnameseLunarAndMath.solarToLunar(2026, 9, 25),
        )
        assertEquals(
            "mùng 1 tháng 6 nhuận năm 2025 (Ất Tỵ) Âm lịch",
            VietnameseLunarAndMath.formatLunarVi(LocalDate.of(2025, 7, 25)),
        )
        assertEquals(
            "ngày 15 tháng 8 năm 2026 (Bính Ngọ) Âm lịch",
            VietnameseLunarAndMath.formatLunarVi(LocalDate.of(2026, 9, 25)),
        )
        assertTrue(VietnameseLunarAndMath.formatTodayLunarVi().contains("Âm lịch"))
    }

    @Test
    fun spokenVietnameseMoneyAndArithmeticComputeAccurately() {
        assertEquals(
            ReflexIntent.DirectAnswer("235.000 đồng", "math"),
            VietnameseReflexClassifier.classify("150 nghìn cộng 85 nghìn bằng mấy"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("155.000 đồng", "math"),
            VietnameseReflexClassifier.classify("500 nghìn trừ 345 nghìn còn bao nhiêu"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("200.000 đồng", "math"),
            VietnameseReflexClassifier.classify("25% của 800 nghìn"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("180", "math"),
            VietnameseReflexClassifier.classify("12 nhân 15 bằng bao nhiêu"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("2.000.000 đồng", "math"),
            VietnameseReflexClassifier.classify("Dạ Vela ơi tính giúp bác 1 triệu rưỡi cộng 500k bằng mấy ạ?"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("20", "math"),
            VietnameseReflexClassifier.classify("10 + 2 * 5"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("30", "math"),
            VietnameseReflexClassifier.classify("(10 + 5) * 2"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("Không thể chia cho 0.", "math"),
            VietnameseReflexClassifier.classify("10 chia 0 bằng mấy"),
        )
        assertNull(VietnameseReflexClassifier.classify("20/10"))
        assertNull(VietnameseReflexClassifier.classify("Làm sao để tính 25% của 800 nghìn?"))
    }

    @Test
    fun traditionalVietnameseUnitsAndTemperaturesConvertAccurately() {
        assertEquals(
            ReflexIntent.DirectAnswer("75 gam", "unit_conversion"),
            VietnameseReflexClassifier.classify("2 cây vàng là bao nhiêu gam"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("10 chỉ", "unit_conversion"),
            VietnameseReflexClassifier.classify("1 lượng vàng bằng mấy chỉ"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("18,75 gam", "unit_conversion"),
            VietnameseReflexClassifier.classify("5 chỉ vàng là bao nhiêu gam"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("20 lạng", "unit_conversion"),
            VietnameseReflexClassifier.classify("2 ký là bao nhiêu lạng"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("1.500 gam", "unit_conversion"),
            VietnameseReflexClassifier.classify("1 cân rưỡi là bao nhiêu gam"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("500 gam", "unit_conversion"),
            VietnameseReflexClassifier.classify("5 lạng là bao nhiêu gam"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("37,8 độ C", "unit_conversion"),
            VietnameseReflexClassifier.classify("100 độ F là bao nhiêu độ C"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("98,6 độ F", "unit_conversion"),
            VietnameseReflexClassifier.classify("37 độ C sang độ F"),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("25,4 cm", "unit_conversion"),
            VietnameseReflexClassifier.classify("10 inch là bao nhiêu cm"),
        )
        // Foreign currency must not be hijacked as Vietnamese mass unit "yến"
        assertNull(VietnameseReflexClassifier.classify("100 yên sang vnd"))
    }

    @Test
    fun solarRelativeDateMathWorksAndRespectsLunarAndTodayGuards() {
        val anchor = LocalDate.of(2026, 5, 19) // Tuesday (Thứ Ba)
        assertEquals(
            ReflexIntent.DirectAnswer("Ngày mai là Thứ Tư, ngày 20 tháng 5 năm 2026.", "relative_date"),
            VietnameseLunarAndMath.classify("Ngày mai là thứ mấy?", anchor),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("Hôm qua là Thứ Hai, ngày 18 tháng 5 năm 2026.", "relative_date"),
            VietnameseLunarAndMath.classify("Hôm qua là thứ mấy?", anchor),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("10 ngày nữa là Thứ Sáu, ngày 29 tháng 5 năm 2026.", "relative_date"),
            VietnameseLunarAndMath.classify("10 ngày nữa là thứ mấy?", anchor),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("3 ngày trước là Thứ Bảy, ngày 16 tháng 5 năm 2026.", "relative_date"),
            VietnameseLunarAndMath.classify("3 ngày trước là ngày mấy?", anchor),
        )
        assertEquals(
            ReflexIntent.DirectAnswer("Thứ Tư tuần sau là ngày 27 tháng 5 năm 2026.", "relative_date"),
            VietnameseLunarAndMath.classify("Thứ tư tuần sau là ngày mấy?", anchor),
        )

        // QueryDate is unchanged; the lunar day is now answered on the phone (VietnameseToolCommands), no longer left to the agent
        assertEquals(ReflexIntent.QueryDate, VietnameseReflexClassifier.classify("Bữa nay ngày mấy rồi con"))
        assertEquals(ReflexIntent.LunarDate(0), VietnameseReflexClassifier.classify("Hôm nay là mùng mấy âm lịch?"))
        assertNull(VietnameseLunarAndMath.classify("Hôm nay là mùng mấy âm lịch?", anchor))
    }

    @Test
    fun intentGateFastPassHandlesExpandedVietnamesePrefixes() {
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("Xem thời tiết Hà Nội hôm nay"))
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("xem gia vang hom nay"))
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("Đọc tin nhắn mới giúp bác"))
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("doc tin nhan moi"))
        assertEquals(IntentGate.Intent.Act, IntentGate.fastPassVietnamese("Chụp ảnh màn hình"))
        assertEquals(IntentGate.Intent.Act, IntentGate.fastPassVietnamese("chup man hinh"))
        assertEquals(IntentGate.Intent.Act, IntentGate.fastPassVietnamese("Nhắc tôi uống thuốc lúc 8 giờ"))
        assertEquals(IntentGate.Intent.Act, IntentGate.fastPassVietnamese("nhac toi uong thuoc"))
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("Dịch câu này sang tiếng Anh"))
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("dich sang tieng anh"))
        assertEquals(IntentGate.Intent.Act, IntentGate.fastPassVietnamese("Ghi chú chiều nay mua sữa"))
        assertEquals(IntentGate.Intent.Act, IntentGate.fastPassVietnamese("ghi chu chieu nay mua sua"))
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("Tính 15% của 2 triệu"))
        assertEquals(IntentGate.Intent.Read, IntentGate.fastPassVietnamese("tinh 150 + 85"))

        assertNull(IntentGate.fastPassVietnamese("Nếu chụp màn hình thì người khác có biết không?"))
        assertNull(IntentGate.fastPassVietnamese("Có nên xem phim bây giờ không?"))
        // Unaccented music query "nhac bolero" must not be misread as "nhắc"
        assertNull(IntentGate.fastPassVietnamese("nhac bolero hay nhat"))
    }

    @Test
    fun leakedToolMarkupRecoversPipeToolCallBlocksWithFastGuard() {
        val singlePipe = "<｜tool_call｜>{\"name\":\"phone_tap\",\"arguments\":{\"ref\":\"b1\"}}</｜tool_call｜>"
        val scanSingle = LeakedToolMarkup.scan(singlePipe)
        assertEquals("phone_tap", scanSingle.calls.single().name)
        assertEquals("", scanSingle.text)

        val doublePipe = "<｜｜tool_call｜｜>{\"name\":\"phone_observe\",\"arguments\":{}}</｜｜tool_call｜｜>"
        val scanDouble = LeakedToolMarkup.scan(doublePipe)
        assertEquals("phone_observe", scanDouble.calls.single().name)
        assertEquals("", scanDouble.text)

        val plain = "Xin chào, 150.000 đồng nhé."
        val scanPlain = LeakedToolMarkup.scan(plain)
        assertEquals(plain, scanPlain.text)
        assertTrue(scanPlain.calls.isEmpty())
    }

    @Test
    fun directAnswersNeverContainEmDash() {
        val samples = listOf(
            "150 nghìn cộng 85 nghìn bằng mấy",
            "2 cây vàng là bao nhiêu gam",
            "100 độ F là bao nhiêu độ C",
            "Ngày mai là thứ mấy?",
        )
        for (s in samples) {
            val res = VietnameseReflexClassifier.classify(s) as? ReflexIntent.DirectAnswer
            assertNotNull("Expected DirectAnswer for: $s", res)
            assertFalse(res!!.answerVi.contains('\u2014'))
        }
    }
}
