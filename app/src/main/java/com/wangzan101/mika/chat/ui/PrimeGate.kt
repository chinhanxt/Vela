package com.wangzan101.mika.chat.ui

/**
 * When warming the brain is allowed ([ChatViewModel.primeModel]): at most once per [gapMs], never while the brain is
 * answering something ([begin]'s `busy`) and never while the last warming is still going. Thread-safe.
 */
internal class PrimeGate(private val gapMs: Long = GAP_MS) {
    private var lastAt = Long.MIN_VALUE
    private var running = false

    /** True when a warming may start now; it then counts as running until [end]. */
    @Synchronized
    fun begin(now: Long, busy: Boolean): Boolean {
        if (busy || running || lastAt != Long.MIN_VALUE && now - lastAt < gapMs) return false
        lastAt = now
        running = true
        return true
    }

    @Synchronized
    fun end() { running = false }

    companion object {
        const val GAP_MS = 20_000L
    }
}
