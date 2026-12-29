package com.wangzan101.mika.velahub.look

import org.junit.Assert.assertEquals
import org.junit.Test

class LookVoiceTest {
    @Test fun aMisheardShutterWordStillShoots() {
        for (w in listOf("chụp", "chục", "trụ đi", "chuộc đi", "chú đi", "chụp nhá", "trung", "chub", "Vela chụp đi")) {
            org.junit.Assert.assertTrue(w, LookVoice.beforePhoto(w) is LookCommand.Shoot)
        }
        for (w in listOf("chú Trung gọi", "chung cư này đẹp", "trời hôm nay nóng quá", "thôi")) {
            org.junit.Assert.assertFalse(w, LookVoice.beforePhoto(w) is LookCommand.Shoot)
        }
    }

    @Test fun beforeThePhoto() {
        for (s in listOf("chụp", "Chụp đi", "chụp đi Vela", "Vela ơi chụp", "được rồi", "ok", "chụp luôn", "bấm đi"))
            assertEquals(s, LookCommand.Shoot(null), LookVoice.beforePhoto(s))
        assertEquals(LookCommand.Shoot("thuốc này là thuốc gì"), LookVoice.beforePhoto("thuốc này là thuốc gì"))
        assertEquals(LookCommand.Gallery, LookVoice.beforePhoto("chọn ảnh có sẵn"))
        assertEquals(LookCommand.Gallery, LookVoice.beforePhoto("lấy ảnh trong máy"))
        assertEquals(LookCommand.Done, LookVoice.beforePhoto("thôi"))
        // a sound, or people talking nearby, takes no picture
        for (s in listOf("à", "ừ", "ờ", "vâng", "hôm qua chị đi chợ", "cho anh ly cà phê", "chiều nay họp ở đâu vậy anh", "không biết có kịp không nữa"))
            assertEquals(s, LookCommand.Unclear, LookVoice.beforePhoto(s))
        assertEquals(LookCommand.Unclear, LookVoice.afterAnswer("chị đi chợ"))
        // a long sentence is a conversation next to the phone
        assertEquals(LookCommand.Unclear, LookVoice.afterAnswer("hôm qua anh nói với chị là cái đó mua ở đâu mà sao giá đắt thế không biết"))
    }

    @Test fun afterTheAnswer() {
        assertEquals(LookCommand.ReadAgain, LookVoice.afterAnswer("đọc lại đi"))
        assertEquals(LookCommand.ReadAgain, LookVoice.afterAnswer("nói lại lần nữa"))
        assertEquals(LookCommand.Retake, LookVoice.afterAnswer("chụp lại"))
        assertEquals(LookCommand.Retake, LookVoice.afterAnswer("chụp cái khác"))
        assertEquals(LookCommand.SendFamily, LookVoice.afterAnswer("gửi cho con"))
        assertEquals(LookCommand.SendFamily, LookVoice.afterAnswer("gửi qua zalo cho cháu xem"))
        assertEquals(LookCommand.Done, LookVoice.afterAnswer("cảm ơn"))
        assertEquals(LookCommand.Done, LookVoice.afterAnswer("xong rồi"))
        assertEquals(LookCommand.Ask("uống lúc nào"), LookVoice.afterAnswer("uống lúc nào"))
        assertEquals(LookCommand.Ask("có phải lừa đảo không"), LookVoice.afterAnswer("có phải lừa đảo không"))
    }
}
