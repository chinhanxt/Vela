package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseAppCommandsTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)

    @Test fun messages() {
        assertEquals(ReflexIntent.ReplyMessage("lan", "mẹ ăn cơm rồi"), c("trả lời Lan là mẹ ăn cơm rồi"))
        assertEquals(ReflexIntent.ReplyMessage(null, "mẹ khoẻ"), c("trả lời là mẹ khoẻ"))
        assertEquals(ReflexIntent.ReplyMessage(null, "chiều mẹ về"), c("trả lời tin nhắn đó là chiều mẹ về"))
        assertEquals(ReflexIntent.OpenMessage(null), c("mở tin nhắn vừa rồi"))
        assertEquals(ReflexIntent.OpenMessage("lan"), c("mở tin nhắn của Lan"))
        for (s in listOf("ai vừa nhắn tin", "có ai nhắn tin cho tôi không", "ai nhắn cho tôi vậy")) assertEquals(s, ReflexIntent.WhoWrote, c(s))
        assertEquals(ReflexIntent.ClearNotifications, c("xoá hết thông báo"))
    }

    @Test fun searchInsideApps() {
        assertEquals(ReflexIntent.AppSearch(SearchApp.Shopee, "nồi cơm điện"), c("tìm nồi cơm điện trên shopee"))
        assertEquals(ReflexIntent.AppSearch(SearchApp.Shopee, "dép đi trong nhà"), c("mở shopee tìm dép đi trong nhà"))
        assertEquals(ReflexIntent.AppSearch(SearchApp.TikTok, "cách trồng lan"), c("tìm cách trồng lan trên tiktok"))
        assertEquals(ReflexIntent.AppSearch(SearchApp.PlayStore, "zalo"), c("tải ứng dụng zalo"))
    }

    @Test fun leftToOthers() {
        assertTrue(c("trả lời câu hỏi này là đúng hay sai") !is ReflexIntent.ReplyMessage)
        assertTrue(c("tìm nồi cơm trên shopee rồi đặt mua luôn") !is ReflexIntent.AppSearch)
        assertTrue(c("mở shopee") is ReflexIntent.OpenApp)
        assertTrue(c("đọc thông báo") is ReflexIntent.ReadNotifications)
        assertTrue(c("tìm bài hát lạc trôi trên youtube") is ReflexIntent.YouTubeSearch)
    }
}
