package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phrases from the Vela phone logs (12-18) and the ways elderly users say the same things. */
class PhoneActionRequestTest {
    @Test fun compoundAndSimplePhoneCommandsAreRequests() {
        for (said in listOf(
            "mở youtube và bật một bài nhạc", // run log: answered "Đã mở YouTube và bật…" without doing anything
            "Mở YouTube và bật một bài nhạc nhé",
            "mở youtube",
            "Vela ơi mở youtube cho bà",
            "bạn có thể mở youtube được không",
            "hãy bật nhạc bolero",
            "bật một bài nhạc",
            "phát bài Đêm buồn tỉnh lẻ",
            "gọi cho con gái",
            "nhắn tin cho Lan là tối nay mẹ về muộn",
            "gửi ảnh này cho Lan qua zalo",
            "đặt báo thức sáu giờ sáng",
            "tìm trên youtube bài Duyên phận",
            "chụp ảnh",
            "tôi muốn nghe nhạc",
            "bà muốn xem youtube",
            "mở zalo nhắn cho Lan",
            "đọc tin nhắn mới",
        )) assertTrue(said, PhoneActionRequest.isRequest(said))
    }

    @Test fun chatAndQuestionsAreNotRequests() {
        for (said in listOf(
            "tôi vẫn chưa thấy mở youtube", // a complaint, see isRetry
            "hôm nay trời có lạnh không",
            "bây giờ là mấy giờ rồi con",
            "mở youtube như thế nào",
            "làm sao để bật wifi",
            "tại sao không gọi được",
            "bật mí cho bà một bí mật đi",
            "gọi tôi là bà Tư nhé",
            "nghe nói mai mưa",
            "con có khỏe không",
            "đã mở youtube chưa",
            "cảm ơn con nhé",
            "mở đi",
            "tắt",
            "kể cho bà một câu chuyện",
            "youtube là gì",
        )) assertFalse(said, PhoneActionRequest.isRequest(said))
    }

    @Test fun complaintsThatNothingHappenedAreRetries() {
        for (said in listOf(
            "tôi vẫn chưa thấy mở youtube", // run log, after the false "Đã mở YouTube…"
            "sao vẫn chưa bật nhạc",
            "chưa thấy gì cả",
            "vẫn không thấy gọi",
        )) assertTrue(said, PhoneActionRequest.isRetry(said))
        for (said in listOf("hôm nay trời có lạnh không", "bà chưa ăn cơm", "mở youtube", "tại sao chưa mở được")) {
            assertFalse(said, PhoneActionRequest.isRetry(said))
        }
    }

    @Test fun compoundCommandsNeverHalfMatchTheOpenAppReflex() {
        // opening YouTube alone would do half of it and say "Đã mở YouTube."
        assertNull(VietnameseReflexClassifier.classify("mở youtube và bật một bài nhạc"))
        assertNull(VietnameseReflexClassifier.classify("mở youtube bật nhạc"))
        assertNull(VietnameseReflexClassifier.classify("mở youtube tắt quảng cáo"))
        assertTrue(VietnameseReflexClassifier.classify("mở youtube") is ReflexIntent.OpenApp)
        assertTrue(VietnameseReflexClassifier.classify("bật youtube") is ReflexIntent.OpenApp)
    }
}
