package com.wangzan101.mika.voice

import com.wangzan101.mika.i18n.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class VietnameseTextDetectorTest {
    @Test fun detectsPrecomposedAndCombiningVietnameseText() {
        assertTrue(VietnameseTextDetector.isVietnamese("Mở Zalo và đọc tin nhắn mới nhất."))
        assertTrue(VietnameseTextDetector.isVietnamese("Đặt báo thức lúc 6 giờ sáng"))
        assertTrue(VietnameseTextDetector.isVietnamese("Cảm ơn bạn rất nhiều"))
        assertTrue(VietnameseTextDetector.isVietnamese("Xin chào!"))
        // NFD decomposed combining horn + dot below
        assertTrue(VietnameseTextDetector.isVietnamese("Tiê\u0301ng Viê\u0323t"))
    }

    @Test fun ignoresNonVietnameseLanguages() {
        assertFalse(VietnameseTextDetector.isVietnamese(""))
        assertFalse(VietnameseTextDetector.isVietnamese("   "))
        assertFalse(VietnameseTextDetector.isVietnamese("Hello, please open YouTube and set an alarm."))
        assertFalse(VietnameseTextDetector.isVietnamese("今天天气很好"))
        assertFalse(VietnameseTextDetector.isVietnamese("こんにちは"))
    }

    @Test fun forcesViVnLocaleOnEnglishEmulatorWhenTextOrAppLanguageIsVietnamese() {
        val enUs = Locale.US
        assertEquals(
            Locale.forLanguageTag("vi-VN"),
            VietnameseTextDetector.resolveLocale("Xin chào, tôi là Vela.", AppLanguage.English, enUs),
        )
        assertEquals(
            Locale.forLanguageTag("vi-VN"),
            VietnameseTextDetector.resolveLocale("OK Zalo", AppLanguage.Vietnamese, enUs),
        )
        assertEquals(
            Locale.forLanguageTag("en-US"),
            VietnameseTextDetector.resolveLocale("Hello world", AppLanguage.English, enUs),
        )
    }
}
