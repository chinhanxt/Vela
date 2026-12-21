package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseCareCommandsTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)

    @Test fun emergencyPhrases() {
        for (s in listOf("cứu tôi với", "cứu", "cứu cứu", "Vela ơi cứu tui", "tôi bị ngã", "bà bị té rồi", "tôi khó thở quá",
            "khẩn cấp", "SOS", "giúp tôi với", "tôi không đứng dậy được", "có trộm")) {
            assertTrue(s, c(s) is ReflexIntent.Emergency)
        }
        assertEquals(ReflexIntent.Emergency("bị ngã", explicit = false), c("tôi bị ngã"))
        assertEquals(ReflexIntent.Emergency("đang gặp chuyện khẩn", explicit = true), c("cứu tôi với"))
    }

    @Test fun notEmergency() {
        for (s in listOf("nếu bị ngã thì làm sao", "tin nhắn khẩn cấp này có phải lừa đảo không", "cách sơ cứu khi bị ngã",
            "nghiên cứu về tim mạch", "mở bài hát cứu lấy âm nhạc")) {
            assertTrue(s, c(s) !is ReflexIntent.Emergency)
        }
        assertTrue(c("gọi cấp cứu") is ReflexIntent.QuickCall)
    }

    @Test fun lookModes() {
        val cases = mapOf(
            "nhìn giúp tôi" to LookMode.General,
            "đây là cái gì" to LookMode.General,
            "thuốc này là thuốc gì" to LookMode.Medicine,
            "đọc giúp tôi tờ giấy này" to LookMode.Document,
            "giấy này là giấy gì" to LookMode.Document,
            "xem giúp hoá đơn tiền điện tháng này bao nhiêu" to LookMode.Bill,
            "hộp sữa này còn hạn sử dụng không" to LookMode.Expiry,
            "tờ tiền này bao nhiêu" to LookMode.Money,
            "mã qr này có an toàn không" to LookMode.QrCode,
            "máy giặt báo lỗi gì vậy" to LookMode.Appliance,
            "xem giúp đồ ăn này còn ăn được không" to LookMode.Food,
            "cái áo này màu gì" to LookMode.Clothes,
            "cây này bị sao vậy" to LookMode.Plant,
            "vết này trên tay là gì" to LookMode.Skin,
            "đọc giúp tôi chữ này" to LookMode.ReadText,
            "xem giúp hợp đồng này có vấn đề gì không" to LookMode.Document,
        )
        for ((s, mode) in cases) {
            val i = c(s)
            assertTrue("$s -> $i", i is ReflexIntent.LookHelp)
            assertEquals(s, mode, (i as ReflexIntent.LookHelp).mode)
        }
    }

    @Test fun notLook() {
        for (s in listOf("xem giúp tin nhắn zalo", "đọc tin zalo", "mở camera", "chụp ảnh", "thời tiết hôm nay thế nào",
            "đọc tin tức", "tại sao trời mưa")) {
            assertTrue("$s -> ${c(s)}", c(s) !is ReflexIntent.LookHelp)
        }
    }

    @Test fun namesAndOrdinaryWordsNeverRaiseTheAlarm() {
        for (s in listOf("gọi cho bà Nga", "gọi bà Nga", "con Nga đâu rồi", "nhắn zalo cho em Nga là tối về ăn cơm", "ở đây có chạy xe buýt không",
            "nhắn cho con Hoa là mẹ bị ngã", "goi ba nga", "hôm qua bà bị ngã", "mở cài đặt liên hệ khẩn cấp", "bé tập đi")) {
            assertTrue("$s -> ${c(s)}", c(s) !is ReflexIntent.Emergency)
        }
        // but asking what to do after a fall is a call for help
        assertTrue(c("tôi bị ngã rồi làm sao đây") is ReflexIntent.Emergency)
        assertTrue(c("toi bi nga") is ReflexIntent.Emergency)
    }

    @Test fun lookingThingsUpDoesNotOpenTheCamera() {
        for (s in listOf("đọc cho tôi nghe một câu chuyện", "xem giúp tôi quán ăn nào ngon", "xem giúp tôi bệnh viện gần đây", "kiểm tra giúp tôi pin",
            "làm thế này được không", "xem giúp tôi giá vàng", "máy này còn bao nhiêu pin", "zalo báo lỗi gì vậy", "nhắc tôi uống thuốc này lúc 8 giờ",
            "đọc giúp tôi tin nhắn", "mấy giờ rồi", "hôm nay là ngày mấy")) {
            assertTrue("$s -> ${c(s)}", c(s) !is ReflexIntent.LookHelp)
        }
    }

    @Test fun familyCalls() {
        assertEquals(ReflexIntent.CallFamily(null, urgent = false), c("gọi con"))
        assertEquals(ReflexIntent.CallFamily(null, urgent = true), c("gọi con gấp"))
        assertEquals(ReflexIntent.CallFamily(null, urgent = false), c("gọi cho người nhà"))
        assertEquals(ReflexIntent.CallFamily(null, urgent = true), c("gọi cho đứa nào cũng được, nhanh lên"))
        assertEquals(ReflexIntent.CallFamily("con gái", urgent = false), c("gọi cho con gái"))
        assertEquals(ReflexIntent.CallFamily("con trai", urgent = true), c("Vela ơi gọi con trai tôi gấp"))
        assertEquals(ReflexIntent.CallFamily("thằng tuấn", urgent = true), c("gọi thằng Tuấn gấp"))
        // an ordinary call by name stays an ordinary call
        assertTrue(c("gọi con Hoa") is ReflexIntent.QuickCall)
        assertTrue(c("gọi cấp cứu ngay") !is ReflexIntent.CallFamily)
        assertTrue(c("gọi zalo cho Lan ngay") !is ReflexIntent.CallFamily)
        for (s in listOf("mệt quá", "tôi chóng mặt quá", "bà đau ngực quá")) assertEquals(s, false, (c(s) as ReflexIntent.Emergency).explicit)
    }
}
