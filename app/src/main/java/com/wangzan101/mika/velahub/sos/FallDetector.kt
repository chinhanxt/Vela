package com.wangzan101.mika.velahub.sos

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A fall as the phone feels it, from the accelerometer alone (m/s², gravity included):
 * 1. free fall — the reading drops well under gravity for a moment ([FREE_FALL] for at least [FREE_FALL_MS]);
 * 2. impact — within [IMPACT_WITHIN_MS] it jumps far above gravity ([IMPACT]);
 * 3. lying still — afterwards it stays near gravity, nobody picking the phone up ([STILL_FROM_MS]..[STILL_TO_MS]).
 * A phone that is only dropped and picked up again fails step 3; one dropped on a bed rarely passes step 2. When it does
 * pass, Vela only asks "bác có sao không?" first, so a mistake costs a spoken "không sao".
 */
class FallDetector(private val cooldownMs: Long = COOLDOWN_MS) {
    private enum class Phase { Idle, Falling, Armed, Landed }

    private var phase = Phase.Idle
    private var fallStart = 0L
    private var armedAt = 0L
    private var impactAt = 0L
    private var stillCount = 0
    private var allCount = 0
    private var lastFall = Long.MIN_VALUE / 2

    /** One reading at [tMs]; true once, when a fall has just been recognised. */
    fun feed(x: Float, y: Float, z: Float, tMs: Long): Boolean {
        val g = sqrt(x * x + y * y + z * z)
        when (phase) {
            Phase.Idle -> if (g < FREE_FALL) { phase = Phase.Falling; fallStart = tMs }
            Phase.Falling -> when {
                g < FREE_FALL -> Unit
                tMs - fallStart >= FREE_FALL_MS -> { phase = Phase.Armed; armedAt = tMs; if (g > IMPACT) land(tMs) }
                else -> phase = Phase.Idle
            }
            Phase.Armed -> when {
                g > IMPACT -> land(tMs)
                tMs - armedAt > IMPACT_WITHIN_MS -> phase = Phase.Idle
            }
            Phase.Landed -> {
                val since = tMs - impactAt
                if (since in STILL_FROM_MS..STILL_TO_MS) {
                    allCount++
                    if (abs(g - GRAVITY) < STILL_BAND) stillCount++
                    // somebody is holding or carrying the phone: it was only dropped
                    if (abs(g - GRAVITY) > MOVED) { phase = Phase.Idle; return false }
                }
                if (since > STILL_TO_MS) {
                    phase = Phase.Idle
                    val still = allCount >= MIN_SAMPLES && stillCount >= allCount * STILL_SHARE
                    if (still && tMs - lastFall > cooldownMs) { lastFall = tMs; return true }
                }
            }
        }
        return false
    }

    private fun land(tMs: Long) {
        phase = Phase.Landed
        impactAt = tMs
        stillCount = 0
        allCount = 0
    }

    companion object {
        const val GRAVITY = 9.81f
        const val FREE_FALL = 3.5f
        const val FREE_FALL_MS = 60L
        const val IMPACT = 22f
        const val IMPACT_WITHIN_MS = 1_000L
        const val STILL_FROM_MS = 1_500L
        const val STILL_TO_MS = 4_000L
        const val STILL_BAND = 1.5f
        const val MOVED = 4.5f
        const val STILL_SHARE = 0.85f
        const val MIN_SAMPLES = 20
        const val COOLDOWN_MS = 60_000L
    }
}
