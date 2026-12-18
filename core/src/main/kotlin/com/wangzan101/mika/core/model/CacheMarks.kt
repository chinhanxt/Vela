package com.wangzan101.mika.core.model

/**
 * Whether an OpenAI-compatible request carries explicit `cache_control` marks (see OpenAiCompatModel.withCacheMarks).
 *
 * - [PromptCaching.Explicit] (e.g. the Qwen/DashScope preset): always.
 * - [PromptCaching.None]: never.
 * - [PromptCaching.Implicit] (the default for every other preset and custom endpoint): only through OpenRouter to a model
 *   family that caches by breakpoints. OpenRouter passes `cache_control` through to Anthropic (Claude: nothing is reused
 *   without a breakpoint) and Gemini (it uses the breakpoints for its context cache); for its other providers caching is
 *   automatic and the marks are not needed. Same two marks as for Qwen: the system prompt (tools + system, the large
 *   fixed part of every agent step) and the newest stable message. Anthropic allows four breakpoints; two are used.
 * - Ollama / llama.cpp and other self-hosted servers stay unmarked: they reuse a byte-identical prefix on their own
 *   (see AgentPromptPrefixTest), and some reject content arrays.
 */
object CacheMarks {
    private val BREAKPOINT_FAMILIES = listOf("anthropic/", "google/gemini")

    fun explicit(configured: PromptCaching, endpoint: String, model: String): Boolean = when (configured) {
        PromptCaching.Explicit -> true
        PromptCaching.None -> false
        PromptCaching.Implicit -> viaOpenRouter(endpoint) && model.trim().lowercase().let { m -> BREAKPOINT_FAMILIES.any { m.startsWith(it) } }
    }

    private fun viaOpenRouter(endpoint: String): Boolean {
        val host = endpoint.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
        return host == "openrouter.ai" || host.endsWith(".openrouter.ai")
    }
}
