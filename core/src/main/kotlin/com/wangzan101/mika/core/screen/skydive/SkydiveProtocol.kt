package com.wangzan101.mika.core.screen.skydive

import kotlin.math.abs
import kotlin.math.roundToInt

enum class SkydiveTier(val speedMultiplierLabel: String) {
    DEFAULT_COACH("17x · Chỉ dẫn"),
    FASTEST_AUTO("26x · Siêu tốc"),
}

enum class SkydivePhase {
    IDLE,
    LISTENING_LIVE,
    ACTING_LIVE,
    COACH_HIGHLIGHT,
    SAFETY_PAUSED,
    HUMAN_TAKEOVER,
}

data class SkydiveRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2

    fun clamp(maxW: Int, maxH: Int): SkydiveRect {
        val safeW = maxW.coerceAtLeast(0)
        val safeH = maxH.coerceAtLeast(0)
        val clampedLeft = left.coerceIn(0, safeW)
        val clampedTop = top.coerceIn(0, safeH)
        val clampedRight = right.coerceIn(clampedLeft, safeW)
        val clampedBottom = bottom.coerceIn(clampedTop, safeH)
        return SkydiveRect(
            left = clampedLeft,
            top = clampedTop,
            right = clampedRight,
            bottom = clampedBottom,
        )
    }
}

sealed interface SkydiveAnnotation {
    data class TargetRing(
        val id: String,
        val bounds: SkydiveRect,
        val label: String,
        val stepIndex: Int = 1,
        val isDanger: Boolean = false,
    ) : SkydiveAnnotation

    data class CursorTrail(
        val points: List<Pair<Int, Int>>,
        val clicking: Boolean = false,
    ) : SkydiveAnnotation
}

data class SkydiveFrameDelta(
    val changed: Boolean,
    val motionScore: Float,
    val shouldSendVisualKeyframe: Boolean,
    val summaryVi: String,
)

object SkydiveStreamDiffer {
    private const val MAJOR_SHIFT_THRESHOLD = 0.25f
    private const val KEYFRAME_INTERVAL_MS = 4_000L
    private const val MIN_HASH_MOTION_SCORE = 0.10f

    fun diff(
        prevPackage: String?,
        currPackage: String?,
        prevHash: Long,
        currHash: Long,
        prevElementCount: Int,
        currElementCount: Int,
        elapsedMs: Long,
    ): SkydiveFrameDelta {
        val packageSwitched = prevPackage != currPackage
        val hashChanged = prevHash != currHash
        val elementShiftRatio = computeElementShiftRatio(prevElementCount, currElementCount)
        val majorStructuralShift = elementShiftRatio >= MAJOR_SHIFT_THRESHOLD
        val periodicKeyframe = elapsedMs >= KEYFRAME_INTERVAL_MS && hashChanged
        val shouldSendVisualKeyframe = packageSwitched || majorStructuralShift || periodicKeyframe
        val changed = packageSwitched || hashChanged || prevElementCount != currElementCount

        val motionScore = when {
            packageSwitched -> 1.0f
            elementShiftRatio > 0f -> elementShiftRatio.coerceIn(0f, 1f)
            hashChanged -> MIN_HASH_MOTION_SCORE
            else -> 0f
        }

        val summaryVi = when {
            packageSwitched -> "Chuyển ứng dụng sang ${currPackage ?: "màn hình mới"}"
            majorStructuralShift -> "Cấu trúc màn hình thay đổi lớn (${(elementShiftRatio * 100).roundToInt()}%)"
            periodicKeyframe -> "Làm mới khung hình định kỳ sau ${elapsedMs}ms"
            changed -> "Cập nhật nhẹ trên cùng màn hình"
            else -> "Khung hình ổn định, không có thay đổi"
        }

        return SkydiveFrameDelta(
            changed = changed,
            motionScore = motionScore,
            shouldSendVisualKeyframe = shouldSendVisualKeyframe,
            summaryVi = summaryVi,
        )
    }

    fun interpolateCursorTrail(
        fromX: Int,
        fromY: Int,
        toX: Int,
        toY: Int,
        steps: Int = 7,
    ): List<Pair<Int, Int>> {
        if (steps <= 1) return listOf(toX to toY)
        val dx = toX - fromX
        val dy = toY - fromY
        val denom = (steps - 1).toDouble()
        return (0 until steps).map { index ->
            val t = index.toDouble() / denom
            val inv = 1.0 - t
            val eased = 1.0 - (inv * inv * inv)
            val x = (fromX + dx * eased).roundToInt()
            val y = (fromY + dy * eased).roundToInt()
            x to y
        }
    }

    private fun computeElementShiftRatio(prevElementCount: Int, currElementCount: Int): Float {
        if (prevElementCount <= 0 && currElementCount <= 0) return 0f
        val maxCount = maxOf(prevElementCount, currElementCount, 1)
        return (abs(currElementCount - prevElementCount).toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
    }
}
