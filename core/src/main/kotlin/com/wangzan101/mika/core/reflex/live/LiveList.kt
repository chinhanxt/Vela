package com.wangzan101.mika.core.reflex.live

/** Things kept for somebody in their own words. */
object LiveList {
    data class Changed(val items: List<String>, val told: String, val failed: Boolean = false)

    /** Those that share the most words with [about]; all of them when nothing was named. */
    fun matching(items: List<String>, about: String): List<String> {
        val want = LiveSteps.fold(about).split(' ').filter { it.length > 1 && it !in EMPTY }
        if (want.isEmpty()) return items
        val scored = items.map { i -> i to LiveSteps.fold(i).split(' ').toSet().let { w -> want.count { it in w } } }.filter { it.second > 0 }
        val most = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second == most }.map { it.first }
    }

    fun change(items: List<String>, add: String?, done: String?): Changed {
        if (add != null) {
            val one = add.replace('\n', ' ').trim().take(120)
            if (items.any { LiveSteps.fold(it) == LiveSteps.fold(one) }) return Changed(items, "Việc này có trong danh sách rồi. ${read(items)}")
            if (items.size >= MOST) return Changed(items, "Danh sách đã đầy $MOST việc.", true)
            return (items + one).let { Changed(it, "Đã thêm: $one. Có ${it.size} việc.") }
        }
        if (done != null) {
            val hits = matching(items, done)
            return when {
                hits.isEmpty() || LiveSteps.fold(done).isEmpty() -> Changed(items, "Không thấy việc này. ${read(items)}", true)
                hits.size > 1 -> Changed(items, "Có mấy việc giống vậy: ${hits.joinToString("; ")}. Hỏi rõ việc nào.", true)
                else -> (items - hits[0]).let { Changed(it, "Đã xong: ${hits[0]}. ${read(it)}") }
            }
        }
        return Changed(items, read(items))
    }

    private fun read(items: List<String>) = if (items.isEmpty()) "Danh sách đang trống." else "Còn ${items.size} việc: ${items.joinToString("; ")}."

    private const val MOST = 40
    private val EMPTY = setOf("viec", "cai", "cho", "cua", "toi", "tui", "con", "bac", "la", "ma", "da", "roi", "nho", "dau", "gi")
}
