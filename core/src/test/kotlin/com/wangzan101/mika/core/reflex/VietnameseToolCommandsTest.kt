package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseToolCommandsTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)

    @Test fun anyApp() {
        assertEquals(ReflexIntent.ScreenTap("gửi"), c("bấm vào nút Gửi"))
        assertEquals(ReflexIntent.ScreenTap("đồng ý"), c("nhấn đồng ý đi"))
        assertEquals(ReflexIntent.ScreenTap("cài đặt"), c("Vela ơi chọn mục cài đặt"))
        assertEquals(ReflexIntent.TypeText("xin chào cả nhà"), c("gõ chữ xin chào cả nhà"))
        for (s in listOf("đọc màn hình", "đọc to màn hình này", "đọc cho tôi nghe màn hình", "trên màn hình có gì", "trang này ghi gì vậy"))
            assertEquals(s, ReflexIntent.ReadScreen, c(s))
        assertEquals(ReflexIntent.LockScreen, c("khoá màn hình"))
        assertEquals(ReflexIntent.TakeScreenshot, c("chụp màn hình"))
        assertEquals(ReflexIntent.OpenLastPhoto, c("mở ảnh vừa chụp"))
        assertEquals(ReflexIntent.StorageLeft, c("bộ nhớ còn bao nhiêu"))
        assertEquals(ReflexIntent.StorageLeft, c("điện thoại còn bao nhiêu dung lượng"))
        assertEquals(ReflexIntent.RingerMode(Ringer.Vibrate), c("chuyển sang chế độ rung"))
        assertEquals(ReflexIntent.RingerMode(Ringer.Silent), c("để máy im lặng"))
        assertEquals(ReflexIntent.RingerMode(Ringer.Normal), c("bật chuông lại"))
    }

    @Test fun messagesAreNotTaps() {
        assertTrue(c("nhắn zalo cho Lan là con về muộn") !is ReflexIntent.ScreenTap)
        assertTrue(c("nhan tin cho lan") !is ReflexIntent.ScreenTap)
        assertTrue(c("chụp ảnh") is ReflexIntent.OpenCamera)
    }

    @Test fun lunarAndSums() {
        assertEquals(ReflexIntent.LunarDate(0), c("hôm nay âm lịch ngày mấy"))
        assertEquals(ReflexIntent.LunarDate(1), c("ngày mai là mùng mấy"))
        assertTrue(c("15 nhân 23 bằng mấy") is ReflexIntent.DirectAnswer)
        assertTrue(c("bấm giờ 2 phút 30 giây") is ReflexIntent.SetTimer)
    }

}
