package com.wangzan101.mika.core.reflex.live

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Brings a soft or distant voice up to the loudness a speech server hears best. It follows voices only, so the room between
 * the words is not pumped up, falls at once when somebody speaks up, and never lets a peak clip. Never makes sound softer
 * than it came in, except to keep a peak whole. One thread.
 */
class LiveGain(startDb: Double = 0.0) {
    /** What is added now; worth keeping for the next talk, whose first word then is already loud enough. */
    var gainDb: Double = startDb.coerceIn(0.0, MOST_DB)
        private set
    private var voiceDb = Double.NaN
    private var floorDb = Double.NaN
    private var silent = 0
    private var last = 10.0.pow(gainDb / 20)

    /** [voice]: how sure the voice detector is about this block (0 to 1), or below 0 when there is none. The block itself is left as it is. */
    fun louder(block: ShortArray, voice: Float): ShortArray {
        if (block.isEmpty()) return block
        var sum = 0.0
        var peak = 1
        for (s in block) { sum += s.toDouble() * s; peak = maxOf(peak, abs(s.toInt())) }
        val db = 20 * log10(sqrt(sum / block.size).coerceAtLeast(1.0) / 32768)
        // the quietest of the last seconds is the room: a voice too faint for the detector to be sure of still stands out from it
        floorDb = if (floorDb.isNaN() || db < floorDb) db else floorDb + FLOOR_RISE * (db - floorDb)
        val above = db > floorDb + ABOVE_ROOM_DB
        if (voice >= SURE || above && (voice < 0 || voice >= MAYBE)) {
            silent = 0
            voiceDb = if (voiceDb.isNaN()) db else voiceDb + (if (db > voiceDb) .4 else .04) * (db - voiceDb)
            val want = (TARGET_DB - voiceDb).coerceIn(0.0, MOST_DB)
            gainDb += if (want < gainDb) .5 * (want - gainDb) else minOf(want - gainDb, RISE_DB)
        } else if (++silent > PATIENCE && gainDb > REST_DB) {
            // nobody has spoken for a while: a fan or a television next door must not be brought up to a voice
            gainDb -= FALL_DB
        }
        val next = minOf(10.0.pow(gainDb / 20), TOP / peak)
        val from = minOf(last, TOP / peak)
        last = next
        if (from == 1.0 && next == 1.0) return block
        return ShortArray(block.size) { i -> (block[i] * (from + (next - from) * (i + 1) / block.size)).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private companion object {
        const val TARGET_DB = -20.0
        const val MOST_DB = 30.0
        const val RISE_DB = 3.0
        const val SURE = .5f
        const val MAYBE = .12f
        /** 2 s without a voice; then down by 5 dB a second to a little above nothing. */
        const val PATIENCE = 100
        const val FALL_DB = .1
        const val REST_DB = 8.0
        const val ABOVE_ROOM_DB = 12.0
        const val FLOOR_RISE = .004
        const val TOP = 30_000.0
    }
}
