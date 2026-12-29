package com.wangzan101.mika.core.reflex.live

/** What was left undone and where the person was before: for "làm tiếp đi" and "quay lại chỗ lúc nãy". */
class LiveTrail(private val now: () -> Long) {
    data class Row(val steps: List<LiveStep>, val app: String?, val at: Long)
    data class Place(val app: String, val at: Long)

    private var row: Row? = null
    private val places = ArrayDeque<Place>()

    /** A row ended after its first [done] steps, in [app]. */
    fun stopped(steps: List<LiveStep>, done: Int, app: String?) {
        row = steps.drop(done).takeIf { it.isNotEmpty() }?.let { Row(it, app, now()) }
    }

    /** What is still to do of the last row; null when it is finished or too long ago to go on without asking. */
    fun left(): Row? = row?.takeIf { now() - it.at <= FRESH_MS }

    /** Vela is about to take the person out of [app]. */
    fun leaving(app: String) {
        if (places.lastOrNull()?.app == app) places.removeLast()
        places.addLast(Place(app, now()))
        if (places.size > MOST) places.removeFirst()
    }

    /** The last app that is not [current]. */
    fun before(current: String?): Place? = places.lastOrNull { it.app != current && now() - it.at <= PLACE_MS }

    private companion object {
        const val FRESH_MS = 10 * 60_000L
        const val PLACE_MS = 60 * 60_000L
        const val MOST = 6
    }
}
