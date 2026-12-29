package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EverydaySumsTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)
    private fun sum(s: String, keys: String, spoken: String, show: Boolean = false) = assertEquals(s, ReflexIntent.Calculate(keys, spoken, show), c(s))

    @Test fun market() {
        sum("mua ba ký cam mỗi ký bốn mươi lăm nghìn đưa hai trăm nghìn thối lại bao nhiêu", "200000-3×45000", "Hết 135 nghìn đồng, thối lại 65 nghìn đồng.")
        sum("Mua 3 ký cam, mỗi ký 45 nghìn, đưa 200 nghìn thì thối lại bao nhiêu?", "200000-3×45000", "Hết 135 nghìn đồng, thối lại 65 nghìn đồng.")
        sum("tôi mua hai ký thịt một ký một trăm hai mươi nghìn đưa năm trăm nghìn người ta thối lại bao nhiêu tiền", "500000-2×120000", "Hết 240 nghìn đồng, thối lại 260 nghìn đồng.")
        sum("năm bó rau mười nghìn một bó hết bao nhiêu tiền", "5×10000", "Hết 50 nghìn đồng.")
        sum("đi chợ hết một trăm ba mươi lăm nghìn đưa hai trăm nghìn thì thối lại bao nhiêu", "200000-135000", "Thối lại 65 nghìn đồng.")
        sum("mua hai ký rưỡi gạo mỗi ký hai mươi nghìn hết bao nhiêu", "2.5×20000", "Hết 50 nghìn đồng.")
        sum("mua ba ký cam mỗi ký bốn lăm đưa hai trăm nghìn thối lại bao nhiêu", "200000-3×45000", "Hết 135 nghìn đồng, thối lại 65 nghìn đồng.")
    }

    @Test fun home() {
        sum("tiền điện bốn trăm năm mươi nghìn tiền nước một trăm hai mươi nghìn tổng cộng bao nhiêu", "450000+120000", "Tất cả là 570 nghìn đồng.")
        sum("lương hưu năm triệu tiêu hết ba triệu hai còn lại bao nhiêu", "5000000-3200000", "Còn lại 1 triệu 800 nghìn đồng.")
        sum("năm trăm nghìn chia đều cho bốn người mỗi người được bao nhiêu", "500000÷4", "Mỗi người 125 nghìn đồng.")
        sum("cái áo ba trăm nghìn giảm hai mươi phần trăm còn bao nhiêu", "300000-60000", "Giảm 60 nghìn đồng, còn 240 nghìn đồng.")
        sum("mỗi ngày uống hai viên ba mươi ngày hết bao nhiêu viên", "30×2", "Hết 60 viên.")
        sum("rau hai mươi nghìn thịt tám mươi lăm nghìn cá sáu mươi nghìn hết tất cả bao nhiêu", "20000+85000+60000", "Tất cả là 165 nghìn đồng.")
    }

    /** Said while filming on 23 December: "15 ca" is 15 thousand, and nobody says "đưa". */
    @Test fun asFilmed() {
        sum("mở máy tính lên một ký cam mười năm ca vậy ba ký thì bao nhiêu tiền", "3×15000", "Hết 45 nghìn đồng.", true)
        sum("mở máy tính lên đi chợ mua một ký gà một ký mười lăm ngàn hai trăm ngàn thối lại bao nhiêu", "200000-15000", "Thối lại 185 nghìn đồng.", true)
        assertNull(EverydaySums.match("một ca nước với hai trái chanh thì bao nhiêu tiền"))
    }

    @Test fun onlyNumbers() {
        assertTrue(c("150 nghìn cộng 85 nghìn bằng mấy") is ReflexIntent.DirectAnswer)
        val said = c("một trăm năm mươi nghìn cộng tám mươi lăm nghìn bằng bao nhiêu")
        assertEquals("$said", "235", Regex("""\d+""").find((said as? ReflexIntent.Calculate)?.spoken ?: (said as ReflexIntent.DirectAnswer).answerVi)?.value)
    }

    @Test fun calculatorShown() {
        sum("Vela ơi mở máy tính tính giùm tui 12 nhân 15", "12×15", "Bằng 180.", true)
        sum("mở máy tính tính giúp tôi năm trăm nghìn trừ ba trăm bốn mươi lăm nghìn", "500000-345000", "Bằng 155 nghìn đồng.", true)
        sum("mở máy tính lên tính giùm tui mua ba ký cam mỗi ký bốn mươi lăm nghìn đưa hai trăm nghìn thối lại bao nhiêu", "200000-3×45000", "Hết 135 nghìn đồng, thối lại 65 nghìn đồng.", true)
        sum("mở máy tính rồi cộng giúp bà một trăm hai mươi nghìn với tám mươi nghìn", "120000+80000", "Tất cả là 200 nghìn đồng.", true)
        sum("mở máy tính tính giùm tui một trăm chia ba", "100÷3", "Bằng 33,33.", true)
        assertEquals(ReflexIntent.Calculate("", "Vâng, bác đọc phép tính đi ạ.", true), c("mở máy tính tính giùm tui"))
        assertTrue(c("mở máy tính") is ReflexIntent.OpenApp)
        assertEquals(ReflexIntent.Calculate("", "Vâng, bác đọc phép tính đi ạ.", true), c("vê la ơi mở máy tính giùm tui"))
        sum("mở máy tính giùm tui mua ba ký cam mỗi ký bốn mươi lăm nghìn đưa hai trăm nghìn thì thối lại bao nhiêu", "200000-3×45000", "Hết 135 nghìn đồng, thối lại 65 nghìn đồng.", true)
        assertEquals("12×15", EverydaySums.keysFor("12 nhân 15 bằng bao nhiêu")?.keys)
    }

    @Test fun aBreathInTheMiddle() {
        for (s in listOf("mở máy tính tính giùm tui", "Vela ơi mở máy tính tính giúp tôi", "mua ba ký cam", "mua ba ký cam mỗi ký bốn mươi lăm nghìn",
            "mở máy tính tính giùm tui mua ba ký cam", "tiền điện bốn trăm năm mươi nghìn", "lương hưu năm triệu")) assertTrue(s, EverydaySums.unfinished(s))
        for (s in listOf("mở máy tính", "mua ba ký cam mỗi ký bốn mươi lăm nghìn hết bao nhiêu", "mở máy tính tính giùm tui 12 nhân 15", "gọi cho con", "mở youtube",
            "có", "đặt báo thức sáu giờ", "tôi bị đau bụng", "mười hai nhân mười lăm")) assertEquals(s, false, EverydaySums.unfinished(s))
        // the beginning was lost: no guess
        assertNull(EverydaySums.match("mỗi ký bốn mươi lăm nghìn đưa hai trăm nghìn thối lại bao nhiêu"))
    }

    @Test fun numbersThatFindNoPlaceGoToTheModel() {
        for (s in listOf(
            "mua ba ký cam bốn mươi lăm nghìn hết bao nhiêu", "vay mười triệu lãi một trăm nghìn mỗi tháng ba tháng trả bao nhiêu",
            "tìm quạt năm trăm nghìn với quạt ba trăm nghìn cái nào tốt", "chuyển năm trăm nghìn cho Lan", "ba con gà bao nhiêu tiền",
            "đi từ đây ra chợ hai mươi phút còn mấy phút nữa", "năm nay tôi bao nhiêu tuổi", "tháng này còn mấy ngày",
            "có hai người gọi cho tôi ba lần là ai", "bà có ba con trai hai con gái còn mấy đứa nữa",
        )) assertNull(s, c(s).takeIf { it is ReflexIntent.Calculate })
    }

    @Test fun saidWithTui() {
        assertTrue(c("nhìn giúp tui") is ReflexIntent.LookHelp)
        assertTrue(c("Vela ơi nhìn giúp tui cái này là gì") is ReflexIntent.LookHelp)
        for (s in listOf("mở youtube", "mở youtube giúp tui", "mở giùm tui youtube", "mở giúp tui youtube", "nhờ vela mở youtube", "Vela ơi mở youtube cho tui")) {
            assertEquals(s, "youtube", (c(s) as? ReflexIntent.OpenApp)?.normalizedTarget)
        }
        for (s in listOf("gọi điện cho con", "gọi cho con", "gọi cho con giúp tui", "Vela ơi gọi điện cho con giùm tui", "gọi giùm tui cho con", "nhờ Vela gọi cho con giùm tui", "gọi điện cho con trai giúp tui nha", "gọi cho con đi Vela ơi")) {
            assertTrue("$s -> ${c(s)}", c(s) is ReflexIntent.CallFamily)
        }
    }
}
