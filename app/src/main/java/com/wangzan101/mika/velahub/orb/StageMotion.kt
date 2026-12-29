package com.wangzan101.mika.velahub.orb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The light that shows where Vela touches. Plain numbers stepped once per frame; main thread only.
 * [alive] is false when nothing moves: then no frames are asked for at all, whatever app is underneath.
 */
internal class StageMotion {
    class Ring(val x: Float, val y: Float, val life: Float, val reach: Float, val strength: Float) { var age = 0f }
    class Bar(val left: Float, val top: Float, val right: Float, val bottom: Float) { var age = 0f }
    /** Around a button the person is to press themselves; goes on breathing until it is pressed or [MARK_S] are over. */
    class Mark(val left: Float, val top: Float, val right: Float, val bottom: Float) { var age = 0f }
    class Streak(val left: Float, val top: Float, val right: Float, val bottom: Float, val down: Boolean) { var age = 0f }

    var alive by mutableStateOf(false)
        private set

    var x = Float.NaN; private set
    var y = Float.NaN; private set
    /** 0 hidden, 1 fully there. */
    var shown = 0f; private set
    /** 1 at rest, smaller while pressing. */
    var press = 1f; private set
    val rings = ArrayList<Ring>()
    var bar: Bar? = null; private set
    var streak: Streak? = null; private set

    var mark: Mark? = null; private set

    /** The last places of the light, newest last: x, y pairs with the time they were left. */
    val trail = ArrayDeque<FloatArray>()
    private var clock = 0f
    private var idle = 0f
    private var travel: Travel? = null
    private var pressFor = 0f

    /** Light along the edges of the screen: brighter with every action, resting low while the task goes on. */
    var aura = 0f; private set
    private var auraRest = 0f

    private class Travel(val points: List<Pair<Float, Float>>, val seconds: Float, val bow: Float, val reach: Boolean) {
        var age = 0f
        val lengths = FloatArray(points.size).also { for (i in 1 until points.size) it[i] = it[i - 1] + hypot(points[i].first - points[i - 1].first, points[i].second - points[i - 1].second) }
        fun at(k: Float): Pair<Float, Float> {
            val want = lengths.last() * k
            var i = 1
            while (i < points.lastIndex && lengths[i] < want) i++
            val span = (lengths[i] - lengths[i - 1]).coerceAtLeast(.001f)
            val f = ((want - lengths[i - 1]) / span).coerceIn(0f, 1f)
            val (ax, ay) = points[i - 1]
            val (bx, by) = points[i]
            // a slight arc, the way a hand moves
            val lift = sin(k * PI.toFloat()) * bow
            val dx = bx - ax
            val dy = by - ay
            val len = hypot(dx, dy).coerceAtLeast(1f)
            return (ax + dx * f - dy / len * lift) to (ay + dy * f + dx / len * lift)
        }
    }

    private fun wake() { idle = 0f; aura = 1f; alive = true }

    /** Working or not: lights the edges, or lets them go out. */
    fun working(on: Boolean) {
        val rest = if (on) AURA_REST else 0f
        if (rest == auraRest) return
        auraRest = rest
        alive = true
    }

    /** Where the light is on its way to, with how near it is (0 far … 1 there): the spot about to be touched. */
    var target: FloatArray? = null; private set

    fun glideTo(tx: Float, ty: Float, seconds: Float) {
        wake()
        if (x.isNaN() || shown < .05f) { x = tx; y = ty + 220f }
        val far = hypot(tx - x, ty - y)
        travel = Travel(listOf(x to y, tx to ty), seconds, min(far * .13f, 90f), true)
        target = floatArrayOf(tx, ty, 0f)
    }

    fun tap(tx: Float, ty: Float) {
        wake()
        travel = null
        target = null
        x = tx; y = ty
        pressFor = .12f
        rings += Ring(tx, ty, .62f, 92f, 1f)
        rings += Ring(tx, ty, .80f, 150f, .45f)
    }

    fun hold(tx: Float, ty: Float, ms: Long) {
        tap(tx, ty)
        pressFor = ms / 1000f
    }

    fun drag(points: List<Pair<Float, Float>>, ms: Long) {
        if (points.size < 2) return
        wake()
        x = points.first().first; y = points.first().second
        pressFor = ms / 1000f
        rings += Ring(x, y, .5f, 70f, .7f)
        travel = Travel(points, (ms / 1000f).coerceAtLeast(.05f), 0f, false)
    }

    fun scroll(left: Float, top: Float, right: Float, bottom: Float, down: Boolean) {
        wake()
        streak = Streak(left, top, right, bottom, down)
    }

    fun typing(left: Float, top: Float, right: Float, bottom: Float) {
        wake()
        bar = Bar(left, top, right, bottom)
    }

    fun mark(left: Float, top: Float, right: Float, bottom: Float) {
        mark = Mark(left, top, right, bottom)
        alive = true
    }

    fun unmark() { mark = null }

    /** The end of a task: waves from the dock, without bringing the travelling light back. */
    fun bloom(cx: Float, cy: Float) {
        idle = IDLE_S
        alive = true
        rings += Ring(cx, cy, 1.1f, 900f, .55f)
        rings += Ring(cx, cy, 1.5f, 1400f, .30f)
    }

    fun rest() { idle = IDLE_S; travel = null; target = null; working(false) }

    fun step(dt: Float) {
        clock += dt
        idle += dt
        travel?.let { t ->
            t.age += dt
            val k = (t.age / t.seconds).coerceIn(0f, 1f)
            // a hand speeds up and slows down evenly (least jerk); a drag follows the finger that is really moving
            val (nx, ny) = t.at(if (t.reach) k * k * k * (10f - 15f * k + 6f * k * k) else k)
            if (t.reach) target?.set(2, k)
            x = nx; y = ny
            trail.addLast(floatArrayOf(nx, ny, clock))
            if (k >= 1f) travel = null
        }
        while (trail.isNotEmpty() && clock - trail.first()[2] > TRAIL_S) trail.removeFirst()
        pressFor -= dt
        press += ((if (pressFor > 0f) .72f else 1f) - press) * OrbMotion.ease(dt, .05f)
        val want = if (idle < IDLE_S && !x.isNaN()) 1f else 0f
        shown += (want - shown) * OrbMotion.ease(dt, if (want > shown) .06f else .22f)
        rings.forEach { it.age += dt }
        rings.removeAll { it.age >= it.life }
        bar?.let { it.age += dt; if (it.age > BAR_S) bar = null }
        streak?.let { it.age += dt; if (it.age > STREAK_S) streak = null }
        mark?.let { it.age += dt; if (it.age > MARK_S) mark = null }
        val glow = if (want > 0f) .75f.coerceAtLeast(auraRest) else auraRest
        aura += (glow - aura) * OrbMotion.ease(dt, if (glow > aura) .12f else .45f)
        if (kotlin.math.abs(aura - auraRest) < .01f) aura = auraRest
        if (want == 0f && aura == auraRest && shown < .01f && rings.isEmpty() && bar == null && streak == null && mark == null) {
            shown = 0f
            trail.clear()
            alive = false
        }
    }

    /** How old a trail point is, 0 fresh … 1 gone. */
    fun fade(point: FloatArray): Float = ((clock - point[2]) / TRAIL_S).coerceIn(0f, 1f)

    companion object {
        private const val AURA_REST = .38f
        const val TRAIL_S = .30f
        const val BAR_S = 1.1f
        const val STREAK_S = .7f
        /** Old fingers take their time. */
        const val MARK_S = 20f
        /** The light stays this long after the last action, then fades and stops asking for frames. */
        const val IDLE_S = 1.6f
    }
}
