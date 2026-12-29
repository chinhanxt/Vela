package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseEverydayCommandsTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)

    @Test
    fun youtubeWithoutASearchVerbSearches() {
        assertEquals(ReflexIntent.YouTubeSearch("nhạc sơn tùng"), c("mở youtube nhạc sơn tùng"))
        assertEquals(ReflexIntent.YouTubeSearch("sơn tùng"), c("mở youtube bài nhạc sơn tùng"))
        assertEquals(ReflexIntent.YouTubeSearch("nhạc sơn tùng"), c("mở youtube tìm nhạc sơn tùng"))
        assertNull(c("mở youtube rồi bật wifi"))
    }

    @Test
    fun alarmsWithoutTheWordAlarm() {
        assertEquals(ReflexIntent.SetAlarm(7, 0), c("đặt bảy giờ sáng ngày mai"))
        assertEquals(ReflexIntent.SetAlarm(5, 30), c("đánh thức tôi lúc 5 giờ rưỡi sáng"))
        assertEquals(ReflexIntent.SetAlarm(6, 0), c("gọi tôi dậy lúc 6 giờ"))
        assertNull(c("đặt xe grab lúc 7 giờ"))
        assertNull(c("đặt lịch khám bệnh 8 giờ sáng mai"))
    }

    @Test
    fun remindersBecomeLabelledAlarmsOrTimers() {
        assertEquals(ReflexIntent.MedicineRemind(20, 0, "thuốc"), c("nhắc tôi uống thuốc lúc tám giờ tối"))
        assertEquals(ReflexIntent.MedicineRemind(20, 0, "thuốc"), c("8 giờ tối nhắc tôi uống thuốc"))
        assertEquals(ReflexIntent.SetTimer(30 * 60, "tắt bếp"), c("nhắc tôi tắt bếp sau 30 phút"))
        assertEquals(ReflexIntent.SetTimer(15 * 60, "lấy quần áo"), c("15 phút nữa nhắc tôi lấy quần áo"))
        assertNull(c("nhắc lại cho tôi chuyện hôm qua"))
    }

    @Test
    fun camera() {
        assertEquals(ReflexIntent.OpenCamera(video = false, selfie = false), c("chụp ảnh"))
        assertEquals(ReflexIntent.OpenCamera(video = false, selfie = false), c("mở camera chụp ảnh"))
        assertEquals(ReflexIntent.OpenCamera(video = true, selfie = false), c("quay video"))
        assertEquals(ReflexIntent.OpenCamera(video = false, selfie = true), c("chụp selfie"))
        assertNull(c("chụp màn hình rồi gửi cho con"))
    }

    @Test
    fun weatherIsAnsweredEvenAsAQuestion() {
        for (s in listOf("trời lạnh người già nên mặc sao", "trời nóng nên uống gì")) assertFalse(s, c(s) is ReflexIntent.Weather)
        assertEquals(ReflexIntent.Weather(null, 0), c("thời tiết hôm nay thế nào"))
        assertEquals(ReflexIntent.Weather(null, 1), c("ngày mai trời có mưa không"))
        assertEquals(ReflexIntent.Weather("đà lạt", 0), c("thời tiết ở đà lạt"))
        assertEquals(ReflexIntent.Weather("đà lạt", 1), c("ngày mai ở đà lạt trời có mưa không"))
        assertNull(c("tại sao thời tiết lại nóng như vậy"))
    }

    @Test
    fun news() {
        assertEquals(ReflexIntent.ReadNews, c("xem tin tức hôm nay"))
        assertEquals(ReflexIntent.ReadNews, c("đọc tin tức mới nhất"))
        assertEquals(ReflexIntent.ReadNews, c("tin tức hôm nay"))
    }

    @Test
    fun sms() {
        assertEquals(ReflexIntent.ComposeSms("con gái", "mẹ khỏe"), c("gửi tin nhắn cho con gái là mẹ khỏe"))
        assertEquals(ReflexIntent.ComposeSms("anh hai", ""), c("nhắn tin cho anh hai"))
    }

    @Test
    fun zaloReadAndSend() {
        assertEquals(ReflexIntent.ZaloRead(null), c("mở zalo xem tin nhắn mới nhất"))
        assertEquals(ReflexIntent.ZaloRead("con gái"), c("đọc tin nhắn zalo của con gái"))
        assertEquals(ReflexIntent.ZaloRead(null), c("đọc tin nhắn zalo"))
        assertEquals(ReflexIntent.ZaloRead("con gái"), c("con gái nhắn gì trên zalo"))
        assertEquals(ReflexIntent.ZaloSend("con trai", "tối nay bố về"), c("nhắn zalo cho con trai là tối nay bố về"))
        assertEquals(ReflexIntent.ZaloSend("con trai", "bố về rồi"), c("gửi tin nhắn zalo cho con trai là bố về rồi"))
        assertEquals(ReflexIntent.ZaloChat("con gái", call = true, video = true), c("gọi video zalo cho con gái"))
        assertEquals(ReflexIntent.ZaloChat("con gái", call = true, video = false), c("gọi zalo cho con gái"))
        val group = c("nhắn zalo cho nhóm gia đình là chiều nay họp")
        assertFalse(group is ReflexIntent.ZaloSend)
    }

    @Test
    fun sendDraftPhrases() {
        assertEquals(ReflexIntent.SendDraft, c("gửi đi"))
        assertEquals(ReflexIntent.SendDraft, c("ok gửi luôn"))
        assertEquals(ReflexIntent.SendDraft, c("được rồi gửi đi"))
        assertFalse(c("gửi ảnh cho con") is ReflexIntent.SendDraft)
    }

    @Test
    fun oldBehaviourKept() {
        assertEquals(ReflexIntent.SetAlarm(7, 0), c("đặt báo thức bảy giờ sáng mai"))
        assertEquals(ReflexIntent.CallFamily("con trai", urgent = false), c("gọi cho con trai"))
        assertTrue(c("mở facebook") is ReflexIntent.OpenApp)
        assertTrue(c("bật wifi") is ReflexIntent.ToggleSetting)
    }

    @Test
    fun rainWithoutSayingSky() {
        assertEquals(ReflexIntent.Weather(null, 1), c("ngày mai có mưa không"))
        assertEquals(ReflexIntent.Weather(null, 0), c("chiều nay có mưa không"))
        assertFalse(c("mai có mua cam không") is ReflexIntent.SetAlarm)
    }
}
