package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VietnameseScamCommandsTest {
    private fun c(s: String) = VietnameseReflexClassifier.classify(s)

    @Test fun askingAboutTheLatestMessageChecksIt() {
        val want = ReflexIntent.CheckScam(ScamSource.LastMessage)
        listOf(
            "tin nhắn vừa rồi có phải lừa đảo không",
            "Vela ơi kiểm tra tin nhắn này có lừa đảo không",
            "xem giúp tôi tin nhắn mới có phải lừa đảo không?",
            "tin nhắn này có lừa đảo không",
        ).forEach { assertEquals(it, want, c(it)) }
    }

    @Test fun copiedLinksAndNotificationsAreCheckedToo() {
        assertEquals(ReflexIntent.CheckScam(ScamSource.Clipboard), c("cái link vừa copy có lừa đảo không"))
        assertEquals(ReflexIntent.CheckScam(ScamSource.Clipboard), c("đường link này có an toàn không"))
        assertEquals(ReflexIntent.CheckScam(ScamSource.LastNotification), c("thông báo vừa rồi có phải lừa đảo không"))
    }

    @Test fun theCallGuardCanBeSwitchedByVoice() {
        assertEquals(ReflexIntent.ScamGuard(true), c("bật chống lừa đảo"))
        assertEquals(ReflexIntent.ScamGuard(true), c("bật chế độ chống lừa đảo khi gọi"))
        assertEquals(ReflexIntent.ScamGuard(false), c("tắt chống lừa đảo"))
        assertEquals(ReflexIntent.ScamGuard(null), c("chống lừa đảo đã bật chưa"))
    }

    @Test fun questionsAboutScamsAndNumbersGoToTheModel() {
        listOf(
            "lừa đảo là gì",
            "làm sao để nhận biết tin nhắn lừa đảo",
            "cách phòng chống lừa đảo qua điện thoại",
            "số này có lừa đảo không",
            "tại sao người ta hay lừa đảo người già",
            "kể chuyện lừa đảo",
        ).forEach { s -> assertFalse(s, c(s) is ReflexIntent.CheckScam || c(s) is ReflexIntent.ScamGuard) }
    }

    @Test fun readingMessagesIsStillReadingMessages() {
        assertEquals(ReflexIntent.ReadUnreadSms, c("đọc tin nhắn mới"))
    }
}
