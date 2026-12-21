package com.wangzan101.mika.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSpeechTest {
    @Test fun readsTheFirstLinesOnly() {
        assertEquals("Kết nối. Wi-Fi.", ScreenSpeech.read(listOf("Kết nối", "  ", "•", "Wi-Fi.")))
        val long = ScreenSpeech.read(List(100) { "Dòng chữ số $it khá là dài" })
        assertTrue(long.length in 300..470)
        assertEquals("", ScreenSpeech.read(emptyList()))
    }
}
