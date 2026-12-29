package com.wangzan101.mika.core.reflex.live

/** Something long that Vela reads out by itself, sentence by sentence, so that it can be stopped and gone on with. */
data class Recital(val title: String, val parts: List<String>, val from: Int = 0) {
    fun left(): List<String> = parts.drop(from)

    /** To go on after it was stopped at sentence [stoppedAt]: from the one before, to find the way back in. */
    fun again(stoppedAt: Int): Recital = copy(from = (stoppedAt - 1).coerceIn(0, (parts.size - 1).coerceAtLeast(0)))

    companion object {
        fun of(title: String, text: String): Recital = Recital(title, text.split(Regex("(?<=[.!?…])[\"”»]?\\s+|\\n+")).map(String::trim).filter(String::isNotEmpty))

        /** The one of [titles] that was meant; null when that is not clear. */
        fun pick(said: String, titles: List<String>): String? {
            val want = LiveSteps.fold(said).split(' ').filter { it.isNotEmpty() && it !in AROUND }
            if (want.size < 2) return titles.firstOrNull { LiveSteps.fold(it) == LiveSteps.fold(said) }
            return titles.filter { t -> " ${LiveSteps.fold(t)} ".let { name -> want.all { " $it " in name } } }.singleOrNull()
        }

        private val AROUND = setOf("truyen", "chuyen", "cau", "doc", "ke", "nghe", "cho", "co", "tich").minus("cau")
    }
}
