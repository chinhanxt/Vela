package com.wangzan101.mika.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheMarksTest {
    private val openRouter = "https://openrouter.ai/api/v1/chat/completions"

    @Test fun presetDecidesWhenItSaysExplicitOrNone() {
        assertTrue(CacheMarks.explicit(PromptCaching.Explicit, "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen3.5-plus"))
        assertFalse(CacheMarks.explicit(PromptCaching.None, openRouter, "anthropic/claude-sonnet-4.5"))
    }

    @Test fun openRouterMarksClaudeAndGemini() {
        assertTrue(CacheMarks.explicit(PromptCaching.Implicit, openRouter, "anthropic/claude-sonnet-4.5"))
        assertTrue(CacheMarks.explicit(PromptCaching.Implicit, openRouter, "google/gemini-2.5-flash"))
        assertTrue(CacheMarks.explicit(PromptCaching.Implicit, "https://OpenRouter.ai/api/v1/chat/completions", " Anthropic/claude-haiku-4.5"))
    }

    @Test fun otherRoutesAndHostsStayUnmarked() {
        // automatic caching on OpenRouter's other providers
        assertFalse(CacheMarks.explicit(PromptCaching.Implicit, openRouter, "openai/gpt-5-mini"))
        assertFalse(CacheMarks.explicit(PromptCaching.Implicit, openRouter, "deepseek/deepseek-chat"))
        assertFalse(CacheMarks.explicit(PromptCaching.Implicit, openRouter, "google/gemma-3-27b-it"))
        // Ollama and look-alike hosts: implicit prefix reuse, no marks
        assertFalse(CacheMarks.explicit(PromptCaching.Implicit, "http://192.168.1.5:11434/v1/chat/completions", "qwen3.5:9b"))
        assertFalse(CacheMarks.explicit(PromptCaching.Implicit, "https://openrouter.ai.evil.example/v1/chat/completions", "anthropic/claude-sonnet-4.5"))
        assertFalse(CacheMarks.explicit(PromptCaching.Implicit, "https://api.anthropic.com/v1/chat/completions", "claude-sonnet-4.5"))
    }
}
