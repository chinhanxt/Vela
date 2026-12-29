package com.wangzan101.mika.core.reflex.live

/**
 * What can be begun while the person is still talking: an app they have already named. Opening one takes a second and does
 * no harm, so it may start before the sentence ends; everything else waits for the whole of it.
 */
object EarlyStart {
    /**
     * The package to open for the words heard so far, [known] giving the one of a name. The name has to be complete: either
     * another word follows it, or the person has [paused] ("mở máy…" may still become "máy ảnh" or "máy tính").
     */
    fun app(partial: String, paused: Boolean, known: (String) -> String?): String? {
        val words = said(partial)
        if (words.isEmpty() || LiveSteps.fold(words[0]) !in OPEN) return null
        val rest = words.drop(1).let { w -> if (LiveSteps.fold(w.take(2).joinToString(" ")) == "ung dung") w.drop(2) else if (w.firstOrNull()?.lowercase() == "app") w.drop(1) else w }
        for (n in minOf(LONGEST_NAME, rest.size) downTo 1) {
            if (n == rest.size && !paused) continue
            val pkg = known(rest.take(n).joinToString(" ")) ?: continue
            // the settings are gone through step by step, and always from their first page
            return pkg.takeIf { it != SETTINGS }
        }
        return null
    }

    /** Whether a sentence beginning like this is still worth reading along. */
    fun mayBe(partial: String): Boolean = said(partial).let { it.isEmpty() || LiveSteps.fold(it[0]) in OPEN }

    private fun said(s: String) = s.trim().split(Regex("[\\s,.!?…]+")).filter(String::isNotEmpty).dropWhile { LiveSteps.fold(it) in BEFORE }

    private val OPEN = setOf("mo", "vao")
    private val BEFORE = setOf("vela", "ve", "la", "oi", "nay", "a", "o", "u", "con")
    private const val LONGEST_NAME = 4
    private const val SETTINGS = "com.android.settings"
}
