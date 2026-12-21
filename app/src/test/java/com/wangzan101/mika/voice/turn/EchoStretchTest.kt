package com.wangzan101.mika.voice.turn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Heard on a real phone on 2026-12-21: Vela answered its own sentences for minutes. */
class EchoStretchTest {
    private val said = "Dạ, hiện tại mình chưa có công việc nào đang dang dở cả. Bạn có cần mình hỗ trợ điều gì không, ví dụ như đặt nhắc nhở, " +
        "kiểm tra tin nhắn, hay tìm kiếm thông tin nào đó? Bạn cứ cho mình biết nhé!"

    @Test fun itsOwnSentencesAreDropped() {
        assertTrue(EchoGuard.isStretchOf("có cần mình hỗ trợ điều gì không ví dụ như đặt nhắc nhở kiểm tra tin nhắn hay tìm kiếm thông tin nào đó báo cho mình biết nhé", said, false))
        assertTrue(EchoGuard.isStretchOf("có việc khác cần mình hỗ trợ hoặc muốn mình chú ý giúp điều gì không",
            "Dạ, mình thấy bạn vừa hủy việc trông coi rồi. Bạn có việc khác cần mình hỗ trợ hoặc muốn mình chú ý giúp điều gì không?", false))
        assertTrue(EchoGuard.isStretchOf("nghe hiện tại điện thoại của bạn đang sạc pin đã đầy ba mươi chín phần trăm",
            "Để mình xem giúp bạn nhé: Hiện tại điện thoại của bạn đang sạc pin, đã đầy ba mươi chín phần trăm.", false))
        assertTrue(EchoGuard.isStretchOf("tin nhắn hay tìm", said, sounding = true))
    }

    @Test fun thePersonIsStillHeard() {
        for (s in listOf("đặt nhắc nhở", "kiểm tra tin nhắn", "gọi zalo cho con", "nhắc tôi uống thuốc lúc tám giờ tối", "hôm nay trời có mưa không", "kiểm tra tin nhắn mới của con gái tôi đi"))
            assertFalse(s, EchoGuard.isStretchOf(s, said, false))
    }
}
