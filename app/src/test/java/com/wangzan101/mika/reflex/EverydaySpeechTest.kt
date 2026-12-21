package com.wangzan101.mika.reflex

import org.junit.Assert.assertEquals
import org.junit.Test

class EverydaySpeechTest {
    @Test
    fun weatherToday() {
        assertEquals(
            "Bây giờ trời có mưa, 27 độ. Hôm nay từ 25 đến 31 độ, khả năng mưa 70 phần trăm. Nhớ mang áo mưa nhé.",
            WeatherSpeech.speak(null, 0, "có mưa", 25, 31, 70, nowTemp = 27, nowDesc = "có mưa"),
        )
    }

    @Test
    fun weatherTomorrowSomewhere() {
        assertEquals(
            "Ngày mai ở Đà Lạt trời nhiều mây, từ 14 đến 22 độ, khả năng mưa 20 phần trăm. Trời lạnh, nhớ mặc ấm nhé.",
            WeatherSpeech.speak("Đà Lạt", 1, "nhiều mây", 14, 22, 20, nowTemp = null, nowDesc = null),
        )
    }

    @Test
    fun newsHeadlines() {
        val rss = "<rss><channel><title>VnExpress</title><item><title><![CDATA[Giá vàng tăng]]></title></item>" +
            "<item><title>Mưa lớn ở miền Trung &amp; Tây Nguyên</title></item><item><title>A</title></item><item><title>B</title></item></channel></rss>"
        val t = NewsSpeech.titles(rss)
        assertEquals(listOf("Giá vàng tăng", "Mưa lớn ở miền Trung & Tây Nguyên", "A"), t)
        assertEquals("Tin mới nhất. Một, Giá vàng tăng. Hai, Mưa lớn ở miền Trung & Tây Nguyên. Ba, A.", NewsSpeech.spoken(t))
    }

    @Test fun firstVideoIsNotAnAdvertisement() {
        val page = """{"adSlotRenderer":{"videoId":"ADADADADADA"}},{"videoRenderer":{"videoId":"yIFbtYYsRJI","thumbnail":{},"title":{"runs":[{"text":"Bolero \u0026 Trữ Tình"}]}}}"""
        org.junit.Assert.assertEquals("yIFbtYYsRJI" to "Bolero & Trữ Tình", ListenPick.first(page))
        org.junit.Assert.assertNull(ListenPick.first("<html></html>"))
    }
}
