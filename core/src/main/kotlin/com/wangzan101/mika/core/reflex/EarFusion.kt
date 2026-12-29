package com.wangzan101.mika.core.reflex

import java.text.Normalizer
import java.util.Locale

/**
 * Two ears, one sentence (after "Fusion-in-Thought", Zalo AI Challenge 2026 LifeMate): two recognisers that err in
 * different ways listen to the same turn. When they agree there is one reading; when they differ, the context decides:
 * a reading that names someone the person knows wins, then one that is a command Vela understands, then the ear listed
 * first. The other reading is kept so the brain can see both and ask back when it matters.
 */
object EarFusion {
    data class Fused(val text: String, val other: String?)

    /**
     * [readings] best ear first (empty or blank ones are skipped); [known] the names and words this person uses (family,
     * contacts, their medicines); [understood] whether a reading is a command Vela acts on.
     */
    fun choose(readings: List<String?>, known: List<String>, understood: (String) -> Boolean): Fused? {
        val all = readings.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        if (all.isEmpty()) return null
        // tones count here ("quá" is not "quả"); for names below they do not (one ear may miss a tone)
        val distinct = all.distinctBy(::plain)
        if (distinct.size == 1) return Fused(all.first(), null)
        val names = known.map(::fold).filter { it.isNotEmpty() }.distinct()
        val best = distinct.withIndex().maxWith(
            compareBy<IndexedValue<String>>({ hits(fold(it.value), names) }, { if (understood(it.value)) 1 else 0 }, { -it.index }),
        ).value
        return Fused(best, distinct.firstOrNull { plain(it) != plain(best) })
    }

    /** How many known names appear whole in [folded]; longer names first so "khanh linh" is not also counted as "linh". */
    internal fun hits(folded: String, names: List<String>): Int {
        var rest = " $folded "
        var n = 0
        for (name in names.sortedByDescending { it.length }) {
            val at = rest.indexOf(" $name ")
            if (at >= 0) { n++; rest = rest.replaceFirst(" $name ", " # ") }
        }
        return n
    }

    private fun plain(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFC)
        .replace(Regex("""[^\p{L}\p{N} ]+"""), " ").replace(Regex("""\s+"""), " ").trim()

    fun fold(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "").replace(Regex("""[^a-z0-9 ]+"""), " ").replace(Regex("""\s+"""), " ").trim()
}

/**
 * Words handed to the second ear before it listens ("hotwords"): the names of family, of people who wrote lately, of the
 * person's medicines. Rules from the LifeMate winners: at most [MAX], each of at least two syllables (one syllable is
 * boosted everywhere), in capitals like the model's own tokens; a lone given name is offered as "CHO LAN" (as in "gọi cho
 * Lan") and with the usual ways of calling someone.
 */
object EarWords {
    const val MAX = 20
    private val VI = Locale.forLanguageTag("vi")
    private val CALLED = listOf("cho", "con", "chị", "anh", "em", "cô", "bà", "ông")

    /** Whole phrases a screen waits for, as hotwords. */
    fun phrases(all: List<String>): List<String> = all.map(::clean).filter { ' ' in it }.map { it.uppercase(VI) }.distinct().take(8)

    fun hotwords(names: List<String>, things: List<String> = emptyList()): List<String> {
        val out = LinkedHashSet<String>()
        fun add(s: String) { val c = clean(s); if (c.split(' ').size in 2..6 && out.size < MAX) out += c.uppercase(VI) }
        for (n in names) {
            val c = clean(n)
            if (c.isEmpty()) continue
            val words = c.split(' ')
            if (words.size >= 2) add(c)
            if (words.size >= 3) add(words.takeLast(2).joinToString(" "))
            val given = words.last()
            for (w in CALLED.take(if (words.size == 1) CALLED.size else 2)) add("$w $given")
        }
        things.forEach(::add)
        return out.toList()
    }

    /** Names to look for in a reading ([EarFusion.choose]): whole names and given names. */
    fun known(names: List<String>, things: List<String> = emptyList()): List<String> =
        (names.flatMap { n -> clean(n).split(' ').let { w -> listOfNotNull(w.joinToString(" "), w.last().takeIf { w.size > 1 }) } } + things.map(::clean))
            .filter { it.isNotBlank() }.distinct()

    private fun clean(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)
        .replace(Regex("""[^\p{L}\s]+"""), " ").replace(Regex("""\s+"""), " ").trim()
}
