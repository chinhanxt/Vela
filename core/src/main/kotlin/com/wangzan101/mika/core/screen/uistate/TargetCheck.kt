package com.wangzan101.mika.core.screen.uistate

import kotlin.math.abs
import kotlin.math.hypot

/** A place on the screen, in pixels. */
data class ScreenBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val x get() = (left + right) / 2
    val y get() = (top + bottom) / 2
    fun meets(o: ScreenBox) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}

/** What became of a button while Vela's light was on its way to it. */
enum class Aimed { Same, Moved, Other }

object TargetCheck {
    /**
     * [nowLabel] and [now] are null when the button is gone. Other words in the same place mean that a list has used the
     * row for something else: that is never the button that was meant. Numbers beside words may run on (a clock, a counter);
     * a label that is a number, or one with more groups of digits than before, is another row.
     */
    fun compare(label: String, at: ScreenBox, nowLabel: String?, now: ScreenBox?): Aimed = when {
        now == null || nowLabel == null || words(nowLabel) != words(label) -> Aimed.Other
        hypot((now.x - at.x).toDouble(), (now.y - at.y).toDouble()) > minOf(at.width, at.height) / 2.0 -> Aimed.Moved
        else -> Aimed.Same
    }

    private fun words(s: String) = s.lowercase().let { if (it.count(Char::isLetter) >= LETTERS) it.replace(NUMBERS, "0") else it }.replace(BLANKS, " ").trim()
    private const val LETTERS = 2
    private val NUMBERS = Regex("\\d+")
    private val BLANKS = Regex("\\s+")
}

/**
 * Where to put the finger on a button that something else half covers: the middle of the largest clear square on it, the
 * nearest to its own middle among equals. After Freedive's PipContact (MIT, (c) 2026 Larry Wang).
 */
object ClearSpot {
    /** Null when no clear square of at least [least] pixels is left. */
    fun of(target: ScreenBox, covers: List<ScreenBox>, least: Int): Pair<Int, Int>? {
        val over = covers.filter { it.meets(target) }
        if (over.isEmpty()) return target.x to target.y
        var low = least
        var high = minOf(target.width, target.height)
        var best: ScreenBox? = null
        while (low <= high) {
            val size = (low + high) / 2
            val spot = square(target, over, size)
            if (spot == null) high = size - 1 else { best = spot; low = size + 1 }
        }
        return best?.let { it.x to it.y }
    }

    /** A clear square of this size can always be pushed against an edge, so only those places are tried. */
    private fun square(t: ScreenBox, over: List<ScreenBox>, size: Int): ScreenBox? {
        val xs = (listOf(t.x - size / 2, t.left, t.right - size) + over.flatMap { listOf(it.right, it.left - size) }).filter { it >= t.left && it + size <= t.right }
        val ys = (listOf(t.y - size / 2, t.top, t.bottom - size) + over.flatMap { listOf(it.bottom, it.top - size) }).filter { it >= t.top && it + size <= t.bottom }
        return xs.flatMap { x -> ys.map { y -> ScreenBox(x, y, x + size, y + size) } }
            .filter { s -> over.none(s::meets) }.minByOrNull { abs(it.x - t.x) + abs(it.y - t.y) }
    }
}
