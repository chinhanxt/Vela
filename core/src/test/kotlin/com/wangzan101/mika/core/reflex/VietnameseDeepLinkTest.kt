package com.wangzan101.mika.core.reflex

import com.wangzan101.mika.core.reflex.ReflexIntent.ControlCommand
import com.wangzan101.mika.core.reflex.ReflexIntent.MediaAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Multi-part commands that one Android intent can do (deep links, media keys) instead of an agent run. */
class VietnameseDeepLinkTest {

    private fun assertTable(table: Map<String, ReflexIntent>) {
        for ((phrase, expected) in table) {
            assertEquals(phrase, expected, VietnameseReflexClassifier.classify(phrase))
        }
    }

    @Test
    fun youtubeSearchPhrasings() = assertTable(
        mapOf(
            "mở youtube tìm nhạc Sơn Tùng" to ReflexIntent.YouTubeSearch("nhạc sơn tùng"),
            "Mở YouTube tìm nhạc Bolero Trịnh Công Sơn" to ReflexIntent.YouTubeSearch("nhạc bolero trịnh công sơn"),
            "mở youtube rồi tìm nhạc Sơn Tùng" to ReflexIntent.YouTubeSearch("nhạc sơn tùng"),
            "mở youtube và tìm cải lương" to ReflexIntent.YouTubeSearch("cải lương"),
            "Dạ Vela ơi mở diu túp xem video nấu phở giúp bác" to ReflexIntent.YouTubeSearch("nấu phở"),
            "mở youtube nghe nhạc trữ tình" to ReflexIntent.YouTubeSearch("nhạc trữ tình"),
            "tìm trên youtube hài Hoài Linh" to ReflexIntent.YouTubeSearch("hài hoài linh"),
            "tìm kiếm trên youtube cách trồng rau" to ReflexIntent.YouTubeSearch("cách trồng rau"),
            "bật bài Lạc Trôi trên youtube" to ReflexIntent.YouTubeSearch("lạc trôi"),
            "phát bài hát Hà Nội mùa thu trên youtube" to ReflexIntent.YouTubeSearch("hà nội mùa thu"),
            "mở bài Diễm xưa trên youtube cho mẹ nghe" to ReflexIntent.YouTubeSearch("diễm xưa"),
            "xem video mèo con trên youtube" to ReflexIntent.YouTubeSearch("mèo con"),
            "tìm thời sự VTV1 trên youtube" to ReflexIntent.YouTubeSearch("thời sự vtv1"),
            "mo youtube tim nhac son tung" to ReflexIntent.YouTubeSearch("nhac son tung"),
        ),
    )

    @Test
    fun genericMusicPhrasings() = assertTable(
        mapOf(
            "bật nhạc Sơn Tùng" to ReflexIntent.PlayMusic("nhạc sơn tùng"),
            "mở nhạc bolero" to ReflexIntent.PlayMusic("nhạc bolero"),
            "phát bài Lạc Trôi" to ReflexIntent.PlayMusic("lạc trôi"),
            "mở bài hát Hà Nội mùa thu" to ReflexIntent.PlayMusic("hà nội mùa thu"),
            "bật bài hát Diễm xưa cho bà nghe" to ReflexIntent.PlayMusic("diễm xưa"),
            "phát ca khúc Nối vòng tay lớn" to ReflexIntent.PlayMusic("nối vòng tay lớn"),
            "bật nhạc" to ReflexIntent.PlayMusic(""),
            "mở nhạc" to ReflexIntent.PlayMusic(""),
            "bật nhạc lên" to ReflexIntent.PlayMusic(""),
            "nghe nhạc" to ReflexIntent.PlayMusic(""),
            "Vela ơi mở nhạc cho bác nghe với" to ReflexIntent.PlayMusic(""),
            "bật một bài nhạc" to ReflexIntent.PlayMusic(""),
            "mở bài hát nào đó" to ReflexIntent.PlayMusic(""),
            "mở bài Một ngày mùa đông" to ReflexIntent.PlayMusic("một ngày mùa đông"),
        ),
    )

    @Test
    fun mapsPhrasings() = assertTable(
        mapOf(
            "chỉ đường đến chợ Bến Thành" to ReflexIntent.MapsQuery("chợ bến thành", directions = true),
            "chỉ đường tới bệnh viện Bạch Mai" to ReflexIntent.MapsQuery("bệnh viện bạch mai", directions = true),
            "đường đi tới Hồ Gươm" to ReflexIntent.MapsQuery("hồ gươm", directions = true),
            "dẫn đường về nhà con gái" to ReflexIntent.MapsQuery("nhà con gái", directions = true),
            "Mở bản đồ chỉ đường tới Hồ Gươm" to ReflexIntent.MapsQuery("hồ gươm", directions = true),
            "mở google maps rồi chỉ đường đến sân bay Tân Sơn Nhất" to
                ReflexIntent.MapsQuery("sân bay tân sơn nhất", directions = true),
            "mở bản đồ tìm nhà thuốc gần đây" to ReflexIntent.MapsQuery("nhà thuốc gần đây", directions = false),
            "tìm trên bản đồ cây xăng" to ReflexIntent.MapsQuery("cây xăng", directions = false),
            "tìm quán phở trên bản đồ" to ReflexIntent.MapsQuery("quán phở", directions = false),
        ),
    )

    @Test
    fun webSearchPhrasings() = assertTable(
        mapOf(
            "tìm trên google giá vàng hôm nay" to ReflexIntent.WebSearch("giá vàng hôm nay"),
            "tra google lịch cắt điện" to ReflexIntent.WebSearch("lịch cắt điện"),
            "tìm kiếm trên mạng công thức nấu chè" to ReflexIntent.WebSearch("công thức nấu chè"),
            "mở google tìm thời tiết Đà Nẵng" to ReflexIntent.WebSearch("thời tiết đà nẵng"),
            "tra cứu số điện thoại bệnh viện trên google" to ReflexIntent.WebSearch("số điện thoại bệnh viện"),
            "lên mạng tìm giá vàng" to ReflexIntent.WebSearch("giá vàng"),
            // the user asked to search: a question-shaped query is still a search
            "tra google tại sao trời mưa" to ReflexIntent.WebSearch("tại sao trời mưa"),
        ),
    )

    @Test
    fun zaloPhrasings() = assertTable(
        mapOf(
            "gọi zalo cho Lan" to ReflexIntent.ZaloChat("lan", call = true),
            "Gọi Zalo cho Lan giúp mẹ" to ReflexIntent.ZaloChat("lan", call = true),
            "gọi video zalo cho con Hoa" to ReflexIntent.ZaloChat("con hoa", call = true, video = true),
            "gọi video cho trần lan" to ReflexIntent.ZaloChat("trần lan", call = true, video = true),
            "gọi zal cho trần lan" to ReflexIntent.ZaloChat("trần lan", call = true),
            "nhắn zalo cho anh Tuấn" to ReflexIntent.ZaloChat("anh tuấn", call = false),
            "gọi cho bác sĩ Hùng qua zalo" to ReflexIntent.ZaloChat("bác sĩ hùng", call = true),
            "mở zalo nhắn cho Lan" to ReflexIntent.ZaloChat("lan", call = false),
            "gọi zalo cho 0901234567" to ReflexIntent.ZaloChat("0901234567", call = true),
        ),
    )

    @Test
    fun mediaControlPhrasings() = assertTable(
        mapOf(
            "dừng nhạc" to ReflexIntent.MediaControl(MediaAction.PAUSE),
            "tạm dừng nhạc" to ReflexIntent.MediaControl(MediaAction.PAUSE),
            "dừng nhạc lại" to ReflexIntent.MediaControl(MediaAction.PAUSE),
            "tắt nhạc" to ReflexIntent.MediaControl(MediaAction.PAUSE),
            "dừng video" to ReflexIntent.MediaControl(MediaAction.PAUSE),
            "tiếp tục phát" to ReflexIntent.MediaControl(MediaAction.PLAY),
            "phát tiếp" to ReflexIntent.MediaControl(MediaAction.PLAY),
            "tiếp tục nghe nhạc" to ReflexIntent.MediaControl(MediaAction.PLAY),
            "bật lại nhạc" to ReflexIntent.MediaControl(MediaAction.PLAY),
            "bài tiếp theo" to ReflexIntent.MediaControl(MediaAction.NEXT),
            "chuyển bài" to ReflexIntent.MediaControl(MediaAction.NEXT),
            "qua bài khác" to ReflexIntent.MediaControl(MediaAction.NEXT),
            "bỏ qua bài này" to ReflexIntent.MediaControl(MediaAction.NEXT),
            "bài trước" to ReflexIntent.MediaControl(MediaAction.PREVIOUS),
            "quay lại bài hát trước" to ReflexIntent.MediaControl(MediaAction.PREVIOUS),
            "mở lại bài trước đó" to ReflexIntent.MediaControl(MediaAction.PREVIOUS),
        ),
    )

    @Test
    fun bareStopAndResumeStayTaskControl() = assertTable(
        mapOf(
            "dừng" to ReflexIntent.TaskControl(ControlCommand.STOP),
            "dừng lại" to ReflexIntent.TaskControl(ControlCommand.STOP),
            "tạm dừng" to ReflexIntent.TaskControl(ControlCommand.STOP),
            "thôi dừng lại" to ReflexIntent.TaskControl(ControlCommand.STOP),
            "tiếp tục" to ReflexIntent.TaskControl(ControlCommand.RESUME),
            "tiếp tục đi" to ReflexIntent.TaskControl(ControlCommand.RESUME),
            "hủy" to ReflexIntent.TaskControl(ControlCommand.CANCEL),
        ),
    )

    @Test
    fun questionsChainsAndRealUiWorkStillGoToTheAgent() {
        listOf(
            "làm sao để mở youtube?",
            "làm sao để tìm nhạc trên youtube",
            "nếu mở youtube tìm nhạc thì có tốn tiền không",
            "mở youtube tìm nhạc rồi chia sẻ cho con",
            "mở youtube tìm nhạc Sơn Tùng rồi gửi cho Lan",
            "tìm trên youtube nhạc Sơn Tùng và chia sẻ qua zalo",
            "bật nhạc Sơn Tùng rồi tắt wifi",
            "bật nhạc Sơn Tùng trên Spotify",
            "bật nhạc chuông",
            "bật nhạc gì hay hay",
            "youtube có bài Lạc Trôi không",
            "chỉ đường đến chợ Bến Thành mất bao lâu",
            "đường tới Hồ Gươm có xa không",
            "chỉ đường tới bệnh viện rồi gọi cho con",
            "tra google giá vàng rồi gửi cho con",
            "Mở Zalo nhắn cho Lan chiều nay về ăn cơm sớm nhé",
            "nhắn zalo cho Lan là chiều nay mẹ về muộn",
            "mở youtube rồi bật wifi",
            "bật wifi rồi mở YouTube cho bác",
            "mở bài tập thể dục buổi sáng",
            "lên mạng tìm",
            // nothing concrete to search on YouTube: the agent picks a song and plays it
            "mở youtube và bật một bài nhạc",
            "mở youtube bật nhạc",
            "bật bài khác đi",
        ).forEach { phrase ->
            val got = VietnameseReflexClassifier.classify(phrase)
            assertFalse("$phrase -> $got", got is ReflexIntent.YouTubeSearch)
            assertFalse("$phrase -> $got", got is ReflexIntent.PlayMusic)
            assertFalse("$phrase -> $got", got is ReflexIntent.MapsQuery)
            assertFalse("$phrase -> $got", got is ReflexIntent.WebSearch)
            assertFalse("$phrase -> $got", got is ReflexIntent.ZaloChat)
        }
        assertNull(VietnameseReflexClassifier.classify("làm sao để mở youtube?"))
        assertNull(VietnameseReflexClassifier.classify("mở youtube tìm nhạc rồi chia sẻ cho con"))
    }

    @Test
    fun plainOpenAppIsUnchanged() {
        assertEquals(ReflexIntent.OpenApp("youtube", "youtube"), VietnameseReflexClassifier.classify("mở youtube"))
        assertEquals(ReflexIntent.OpenApp("bản đồ", "ban do"), VietnameseReflexClassifier.classify("mở bản đồ"))
        assertEquals(ReflexIntent.OpenApp("zalo", "zalo"), VietnameseReflexClassifier.classify("mở zalo"))
        assertEquals(
            ReflexIntent.QuickCall("mẹ", null),
            VietnameseReflexClassifier.classify("gọi cho mẹ"),
        )
    }

    @Test
    fun folkMusicIsAskedForByItsName() {
        assertEquals(ReflexIntent.YouTubeSearch("cải lương"), VietnameseReflexClassifier.classify("mở youtube cải lương"))
        for (s in listOf("nghe cải lương", "mở vọng cổ", "bật bolero")) assertTrue(s, VietnameseReflexClassifier.classify(s) is ReflexIntent.PlayMusic)
    }
}
