package com.wangzan101.mika.core.reflex.live

/** A few seconds between "gửi đi" and the message really going, seen counting down, in which "khoan" still helps. */
object SendPause {
    const val SECONDS = 3

    /** True when the whole pause went by. [clear] is asked before every second and once more at the end; false ends it at once. */
    suspend fun run(seconds: Int, show: (Int) -> Unit, tick: suspend () -> Unit, clear: () -> Boolean): Boolean {
        for (left in seconds downTo 1) {
            if (!clear()) return false
            show(left)
            tick()
        }
        return clear()
    }

    /** [ears]: somebody on this phone listens for "khoan" meanwhile; without that only the button helps. */
    fun line(to: String?, left: Int, ears: Boolean = true): String = "Gửi ${to?.let { "cho $it " }.orEmpty()}sau $left giây. ${if (ears) "Nói «khoan»" else "Bấm Dừng"} để dừng."
}
