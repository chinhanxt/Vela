package com.wangzan101.mika.core.reflex.live

/** [sure]: written without accents, and nobody else is called that. "Hưng" for "Hùng" is not: those are two people. */
data class Hit(val name: String, val sure: Boolean)

/** A name the server's ear wrote down, matched with the names this phone knows. */
object Nearest {
    /** Null when nothing is near enough, or two are equally near: then the person is asked. */
    fun of(said: String, known: List<String>): Hit? {
        val names = known.map(String::trim).filter(String::isNotEmpty).distinct()
        val own = said.trim()
        names.firstOrNull { it.equals(own, ignoreCase = true) }?.let { return Hit(it, true) }
        val want = LiveSteps.fold(own)
        if (want.isEmpty()) return null
        val same = names.filter { LiveSteps.fold(it) == want }
        if (same.isNotEmpty()) return same.singleOrNull()?.let { Hit(it, own.lowercase() == want) }
        val near = names.map { it to far(want, LiveSteps.fold(it)) }.filter { (n, d) -> d <= LiveSteps.fold(n).length / LETTERS_PER_SLIP }
        val least = near.minOfOrNull { it.second } ?: return null
        return near.filter { it.second == least }.singleOrNull()?.let { Hit(it.first, false) }
    }

    /** Letters to change, add or leave out. */
    private fun far(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1).also { it[0] = i + 1 }
            for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
            row = next
        }
        return row.last()
    }

    private const val LETTERS_PER_SLIP = 3
}
