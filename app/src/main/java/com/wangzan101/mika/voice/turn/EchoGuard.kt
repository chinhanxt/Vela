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

    /**
     * Whether [heard], written down while Vela itself was saying [own], holds words of a person. Vela only stops for these:
     * its own voice coming back from the loudspeaker, a cough or one stray word must not cut it off. Two words Vela is not
     * saying are needed, or fewer when they are a whole [answer] ("dừng", "chụp") that is not Vela's either.
     */
    fun personSpoke(heard: String, own: String, answer: (String) -> Boolean = { false }): Boolean {
        // "ờ… ừm…" is not something said to Vela
        val h = spelled(heard).filterNot { it in HUMS }.flatMap(::words)
        if (h.isEmpty()) return false
        // Their words may come right behind an echo of Vela's: judged without the leading words that are Vela's. With
        // accents here, because "thôi" is an order while Vela itself is saying "thối lại 65 nghìn".
        val mine = spelled(own).toSet()
        val theirs = spelled(heard).dropWhile { it in mine }.joinToString(" ")
        if (theirs.isNotEmpty() && answer(theirs)) return true
        val foreign = h.size - inOrder(h, words(own))
        return foreign >= 2 && foreign >= h.size * FOREIGN_SHARE
    }

    /** How many of [h] are in [s] in the same order (longest common subsequence). */
    private fun inOrder(h: List<String>, s: List<String>): Int {
        var row = IntArray(s.size + 1)
        for (a in h) {
            val next = IntArray(s.size + 1)
            for (j in s.indices) next[j + 1] = if (a == s[j]) row[j] + 1 else maxOf(row[j + 1], next[j])
            row = next
        }
        return row.last()
    }

    private val HUMS = setOf("ờ", "ừ", "ừm", "ờm", "ơ", "à", "ừa", "hừm", "ưm", "ậm", "ừmm", "um", "uhm", "uh", "hử", "hở", "ha", "hà", "e", "a", "ư", "ồ", "ôi", "khụ")
    private const val FOREIGN_SHARE = .5f
    private const val LONG_TALK = 5

    fun isEcho(heard: String, spoken: String): Boolean {
        val h = words(heard)
        val s = words(spoken)
        if (h.isEmpty()) return true
        if (s.isEmpty()) return false
        if (h.size <= 2) return (" " + s.joinToString(" ") + " ").contains(" " + h.joinToString(" ") + " ")
        // the words must also come in the order they were said
        return inOrder(h, s) >= h.size * SAME_SHARE
    }

    private fun spelled(text: String): List<String> =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFC).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private const val SAME_SHARE = .7f
}
