package com.wangzan101.mika.voice

import android.os.SystemClock

/**
 * The other ways the phone's recogniser heard the last stretch of speech (it is asked for up to five). Older voices,
 * strong regional accents and a mumble are often written wrong in the first guess and right in the second: when the
 * first one means nothing, the others are tried before Vela says it did not understand.
 */
object HeardAlternates {
    private var top: String = ""
    private var others: List<String> = emptyList()
    private var at = 0L

    @Synchronized fun put(all: List<String>?) {
        val list = all.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        top = list.firstOrNull().orEmpty()
        others = list.drop(1).distinct().filter { it != top }.take(4)
        at = SystemClock.uptimeMillis()
    }

    /**
     * [heard] with its last stretch written the other ways, best first; empty when nothing fresh fits. [heard] may hold
     * earlier stretches in front of the one the alternatives are for.
     */
    @Synchronized fun variants(heard: String): List<String> {
        if (SystemClock.uptimeMillis() - at > FRESH_MS || top.isEmpty() || others.isEmpty()) return emptyList()
        val h = heard.trim()
        val head = when {
            h == top -> ""
            h.endsWith(top) -> h.dropLast(top.length)
            else -> return emptyList()
        }
        return others.map { (head + it).trim() }
    }

    /** The first of [heard] and its variants that [fits], or null. */
    fun firstFitting(heard: String, fits: (String) -> Boolean): String? =
        if (fits(heard)) heard else variants(heard).firstOrNull(fits)

    private const val FRESH_MS = 8_000L
}
