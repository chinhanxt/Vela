package com.wangzan101.mika.settings

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionWarmerTest {
    @Test fun warmingKeepsThePathPrefix() {
        assertEquals(
            "https://t.example/llm/api/generate",
            ConnectionWarmer.ollamaApiUrl("https://t.example/llm/v1".toHttpUrl(), "api/generate").toString(),
        )
        assertEquals(
            "http://h:11434/api/tags",
            ConnectionWarmer.ollamaApiUrl("http://h:11434/v1".toHttpUrl(), "api/tags").toString(),
        )
    }
}
