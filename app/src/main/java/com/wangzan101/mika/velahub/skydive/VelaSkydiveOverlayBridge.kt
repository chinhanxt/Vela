package com.wangzan101.mika.velahub.skydive

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.cap.phone.a11y.OverlayPlacement
import com.wangzan101.mika.cap.phone.a11y.OverlayWindow
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.screen.skydive.SkydiveAnnotation
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

private val EmberColor = Color(0xFFF05A1A)
private val DangerColor = Color(0xFFE53935)
private val SmokedObsidian = Color(0xFF141619)
private val ObsidianInk = Color(0xFFF4F5F7)

private data class TargetOverlayState(
    val ring: SkydiveAnnotation.TargetRing,
    val offsetX: Int,
    val offsetY: Int,
    val padPx: Int,
)

private data class TrailOverlayState(
    val points: List<Pair<Int, Int>>,
    val clicking: Boolean,
    val originX: Int,
    val originY: Int,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * Renders live Skydive vector annotations (`TargetRing`, floating Smoked-Obsidian step badge,
 * and `CursorTrail` arc) directly on the Android display compositor via `ScreenAccessibility`'s
 * `TYPE_ACCESSIBILITY_OVERLAY` host, paired with an emergency human-takeover pill.
 * Gracefully no-ops (returns `false`) when Accessibility is disconnected.
 */
class VelaSkydiveOverlayBridge {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val targetState = MutableStateFlow<TargetOverlayState?>(null)
    private val trailState = MutableStateFlow<TrailOverlayState?>(null)

    private var targetWindow: OverlayWindow? = null
    private var controlWindow: OverlayWindow? = null
    private var trailWindow: OverlayWindow? = null

    private val generation = AtomicLong(0L)

    @Volatile
    private var showingVolatile = false

    @Volatile
    private var onTakeover: (() -> Unit)? = null

    val isShowing: Boolean
        get() = showingVolatile

    fun show(
        annotations: List<SkydiveAnnotation>,
        onHumanTakeover: () -> Unit,
    ): Boolean {
        val service = ScreenAccessibility.instance.value ?: return false
        val gen = generation.incrementAndGet()
        onTakeover = onHumanTakeover
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return showOnMain(service, annotations)
        }
        showingVolatile = true
        mainHandler.post {
            if (generation.get() != gen) return@post
            val activeService = ScreenAccessibility.instance.value
            if (activeService == null) {
                showingVolatile = false
                return@post
            }
            showOnMain(activeService, annotations)
        }
        return true
    }

    fun hide() {
        val gen = generation.incrementAndGet()
        onTakeover = null
        showingVolatile = false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            hideOnMain()
        } else {
            mainHandler.post {
                if (generation.get() != gen) return@post
                hideOnMain()
            }
        }
    }

    private fun showOnMain(
        service: ScreenAccessibility,
        annotations: List<SkydiveAnnotation>,
    ): Boolean {
        val overlays = service.overlays()
        val area = overlays.area()
        val density = service.resources.displayMetrics.density
        val padPx = (20f * density).toInt().coerceAtLeast(16)

        // 1. Compact touchable top-center emergency stop pill
        val topY = area.insetTop + (8f * density).toInt()
        val pillPlacement = OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, x = 0, y = topY)
        val existingControl = controlWindow
        if (existingControl != null && existingControl.isOpen) {
            existingControl.place(pillPlacement)
            existingControl.setVisible(true)
        } else {
            controlWindow = overlays.open(
                placement = pillPlacement,
                touchable = true,
            ) {
                SkydiveEmergencyStopPill {
                    val cb = onTakeover
                    generation.incrementAndGet()
                    onTakeover = null
                    showingVolatile = false
                    hideOnMain()
                    cb?.invoke()
                }
            }
        }

        // 2. Non-touchable TargetRing annotation + floating Smoked-Obsidian step pill
        val target = annotations.filterIsInstance<SkydiveAnnotation.TargetRing>().firstOrNull()
        if (target != null) {
            val winX = (target.bounds.left - padPx).coerceAtLeast(0)
            val winY = (target.bounds.top - padPx).coerceAtLeast(0)
            val placement = OverlayPlacement(Gravity.TOP or Gravity.START, x = winX, y = winY)
            targetState.value = TargetOverlayState(
                ring = target,
                offsetX = (target.bounds.left - winX).coerceAtLeast(0),
                offsetY = (target.bounds.top - winY).coerceAtLeast(0),
                padPx = padPx,
            )
            val existingTarget = targetWindow
            if (existingTarget != null && existingTarget.isOpen) {
                existingTarget.place(placement)
                existingTarget.setVisible(true)
            } else {
                targetWindow = overlays.open(
                    placement = placement,
                    touchable = false,
                ) {
                    SkydiveTargetRingOverlay(targetState)
                }
            }
        } else {
            closeTargetWindow()
        }

        // 3. Optional non-touchable CursorTrail arc overlay
        val trail = annotations.filterIsInstance<SkydiveAnnotation.CursorTrail>().lastOrNull()
        if (trail != null && trail.points.isNotEmpty()) {
            val trailPad = (24f * density).toInt().coerceAtLeast(24)
            var minX = Int.MAX_VALUE
            var minY = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var maxY = Int.MIN_VALUE
            for ((px, py) in trail.points) {
                minX = min(minX, px)
                minY = min(minY, py)
                maxX = max(maxX, px)
                maxY = max(maxY, py)
            }
            val originX = (minX - trailPad).coerceAtLeast(0)
            val originY = (minY - trailPad).coerceAtLeast(0)
            val widthPx = (maxX - originX + trailPad).coerceAtLeast(trailPad * 2)
            val heightPx = (maxY - originY + trailPad).coerceAtLeast(trailPad * 2)
            val trailPlacement = OverlayPlacement(Gravity.TOP or Gravity.START, x = originX, y = originY)
            trailState.value = TrailOverlayState(
                points = trail.points,
                clicking = trail.clicking,
                originX = originX,
                originY = originY,
                widthPx = widthPx,
                heightPx = heightPx,
            )
            val existingTrail = trailWindow
            if (existingTrail != null && existingTrail.isOpen) {
                existingTrail.place(trailPlacement)
                existingTrail.setVisible(true)
            } else {
                trailWindow = overlays.open(
                    placement = trailPlacement,
                    touchable = false,
                ) {
                    SkydiveCursorTrailOverlay(trailState)
                }
            }
        } else {
            closeTrailWindow()
        }

        val open = controlWindow?.isOpen == true || targetWindow?.isOpen == true
        showingVolatile = open
        return open
    }

    private fun hideOnMain() {
        showingVolatile = false
        closeTargetWindow()
        closeTrailWindow()
        controlWindow?.close()
        controlWindow = null
    }

    private fun closeTargetWindow() {
        targetWindow?.close()
        targetWindow = null
        targetState.value = null
    }

    private fun closeTrailWindow() {
        trailWindow?.close()
        trailWindow = null
        trailState.value = null
    }
}

@Composable
private fun SkydiveEmergencyStopPill(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(SmokedObsidian.copy(alpha = 0.94f))
            .border(1.2.dp, EmberColor, RoundedCornerShape(999.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(EmberColor),
        )
        Text(
            text = "Vela Skydive · Chạm để dừng",
            color = ObsidianInk,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SkydiveTargetRingOverlay(stateFlow: MutableStateFlow<TargetOverlayState?>) {
    val payload by stateFlow.collectAsState()
    val current = payload ?: return
    val density = LocalDensity.current
    val transition = rememberInfiniteTransition(label = "skydive-ring-pulse")
    val pulseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )

    val ring = current.ring
    val accent = if (ring.isDanger) DangerColor else EmberColor
    val boxWidthPx = current.offsetX + ring.bounds.width.coerceAtLeast(48) + current.padPx
    val boxHeightPx = current.offsetY + ring.bounds.height.coerceAtLeast(48) + current.padPx
    val boxWidthDp = with(density) { boxWidthPx.toDp() }
    val boxHeightDp = with(density) { boxHeightPx.toDp() }
    val strokeWidthPx = with(density) { 3.dp.toPx() }
    val cornerPx = with(density) { 16.dp.toPx() }
    val expandMaxPx = with(density) { 10.dp.toPx() }
    val ringStroke = remember(strokeWidthPx) { Stroke(width = strokeWidthPx) }

    Column(
        horizontalAlignment = Alignment.Start,
    ) {
        Box(modifier = Modifier.size(boxWidthDp, boxHeightDp)) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val pulse = pulseState.value
                val left = current.offsetX.toFloat()
                val top = current.offsetY.toFloat()
                val w = ring.bounds.width.coerceAtLeast(48).toFloat()
                val h = ring.bounds.height.coerceAtLeast(48).toFloat()

                // Expanding outer pulse halo
                val expand = pulse * expandMaxPx
                val haloAlpha = (1f - pulse) * 0.65f
                drawRoundRect(
                    color = accent.copy(alpha = haloAlpha),
                    topLeft = Offset(left - expand, top - expand),
                    size = Size(w + expand * 2f, h + expand * 2f),
                    cornerRadius = CornerRadius(cornerPx + expand, cornerPx + expand),
                    style = ringStroke,
                )

                // Crisp primary target ring
                drawRoundRect(
                    color = accent.copy(alpha = 0.14f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = ringStroke,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(SmokedObsidian.copy(alpha = 0.94f))
                .border(1.dp, accent, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Text(
                text = "${ring.stepIndex}. ${ring.label}",
                color = ObsidianInk,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SkydiveCursorTrailOverlay(stateFlow: MutableStateFlow<TrailOverlayState?>) {
    val trail by stateFlow.collectAsState()
    val current = trail ?: return
    if (current.points.isEmpty()) return
    val density = LocalDensity.current
    val wDp = with(density) { current.widthPx.toDp() }
    val hDp = with(density) { current.heightPx.toDp() }
    val strokeWidthPx = with(density) { 4.dp.toPx() }
    val clickRadiusPx = with(density) { 18.dp.toPx() }
    val tipRadiusPx = with(density) { 7.dp.toPx() }
    val trailStroke = remember(strokeWidthPx) {
        Stroke(
            width = strokeWidthPx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
    }
    val trailPath = remember { Path() }

    Canvas(modifier = Modifier.size(wDp, hDp)) {
        trailPath.rewind()
        for (index in current.points.indices) {
            val pt = current.points[index]
            val x = (pt.first - current.originX).toFloat()
            val y = (pt.second - current.originY).toFloat()
            if (index == 0) trailPath.moveTo(x, y) else trailPath.lineTo(x, y)
        }
        drawPath(
            path = trailPath,
            color = EmberColor.copy(alpha = 0.85f),
            style = trailStroke,
        )
        val last = current.points.last()
        val tip = Offset((last.first - current.originX).toFloat(), (last.second - current.originY).toFloat())
        if (current.clicking) {
            drawCircle(
                color = EmberColor.copy(alpha = 0.32f),
                radius = clickRadiusPx,
                center = tip,
            )
        }
        drawCircle(
            color = EmberColor,
            radius = tipRadiusPx,
            center = tip,
        )
    }
}
