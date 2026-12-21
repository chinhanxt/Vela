package com.wangzan101.mika.voice.turn

import java.text.Normalizer
import java.util.Locale

/**
 * Tells Vela's own voice, caught by the microphone, from a person talking over it. Compared without tones, because a
 * recogniser hearing a loudspeaker gets those wrong first.
 */
internal object EchoGuard {
    /**
     * Words that are a stretch of something long Vela said a moment ago. Unlike [isEcho] a short phrase is never one unless
     * Vela was [sounding] while it was heard: "đặt nhắc nhở" may well be the person choosing from what Vela offered.
     */
    fun isStretchOf(heard: String, said: String, sounding: Boolean): Boolean {
        val h = words(heard)
        val s = words(said)
        if (h.size < (if (sounding) 2 else LONG_TALK) || s.isEmpty()) return false
        val span = (h.size * 3 / 2).coerceAtLeast(h.size + 1)
        if (h.size <= 2) return isEcho(heard, said)
        return (0..s.size step (h.size / 2).coerceAtLeast(1)).any { i ->
            val piece = s.subList(i, minOf(s.size, i + span))
            piece.isNotEmpty() && isEcho(h.joinToString(" "), piece.joinToString(" "))
        }
    }

    private const val LONG_TALK = 5

    fun isEcho(heard: String, spoken: String): Boolean {
        val h = words(heard)
        val s = words(spoken)
        if (h.isEmpty()) return true
        if (s.isEmpty()) return false
        if (h.size <= 2) return (" " + s.joinToString(" ") + " ").contains(" " + h.joinToString(" ") + " ")
        // longest common subsequence: the words must also come in the order they were said
        var row = IntArray(s.size + 1)
        for (a in h) {
            val next = IntArray(s.size + 1)
            for (j in s.indices) next[j + 1] = if (a == s[j]) row[j] + 1 else maxOf(row[j + 1], next[j])
            row = next
        }
        return row.last() >= h.size * SAME_SHARE
    }

    private fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private const val SAME_SHARE = .7f
}
