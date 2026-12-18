package com.wangzan101.mika.frontdesk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Warming the prompt cache is only done where reading a prompt is free. */
class OwnServerTest {
    @Test fun serversOfOnesOwnArePrimed() {
        assertTrue(ownServer("Ollama", "https://brain.example.org/llm/v1"))
        assertTrue(ownServer("LM Studio", "http://127.0.0.1:1234/v1"))
        assertTrue(ownServer("Máy nhà", "http://192.168.1.20:11434/v1"))
        assertTrue(ownServer("", "http://localhost:11434/v1"))
    }

    @Test fun paidServicesAreNot() {
        assertFalse(ownServer("DeepSeek", "https://api.deepseek.com/v1"))
        assertFalse(ownServer("OpenRouter", "https://openrouter.ai/api/v1"))
        assertFalse(ownServer("", "not a url"))
    }
}
