package com.wangzan101.mika.velahub.orb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.R
import com.wangzan101.mika.cap.phone.a11y.OverlayDrag
import com.wangzan101.mika.cap.phone.a11y.OverlayHold
import com.wangzan101.mika.cap.phone.a11y.OverlayPlacement
import com.wangzan101.mika.cap.phone.a11y.OverlayWindow
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.capsule.CapsuleDock
import com.wangzan101.mika.capsule.CapsuleDocking
import com.wangzan101.mika.capsule.DockArea
import com.wangzan101.mika.capsule.DockSide
import com.wangzan101.mika.core.screen.uistate.ScreenBox
import com.wangzan101.mika.chat.ui.ExchangeStatus
import com.wangzan101.mika.ui.theme.animationsOff
import com.wangzan101.mika.voice.HoldToTalk
import com.wangzan101.mika.voice.VoicePlayback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What the bubble shows: waiting to be called, hearing someone, working on it, or answering aloud. */
internal enum class BubbleMood { Ready, Listening, Thinking, Speaking }

internal enum class TapAction { Listen, Open }

/** Which of Vela's marks is drawn over other apps: never two at once. */
internal enum class AwayMark { None, Bubble, Pill }

/** When and how Vela shows itself over other apps (pure). */
internal object BubbleRules {
    /**
     * Nothing over Vela's own pages or without the accessibility service (there is nowhere to draw); the dock of a task
     * already shows Vela, so beside it only the small pill says the microphone is recording; otherwise an open ear is the
     * bubble.
     */
    fun mark(front: Boolean, earOpen: Boolean, a11y: Boolean, dockShown: Boolean, listening: Boolean): AwayMark = when {
        front || !a11y -> AwayMark.None
        dockShown -> if (listening) AwayMark.Pill else AwayMark.None
        earOpen -> AwayMark.Bubble
        listening -> AwayMark.Pill
        else -> AwayMark.None
    }

    /** The dock stands at the bottom, unless the button Vela is about to press lies under it. */
    fun dockOnTop(target: ScreenBox?, height: Int, insetBottom: Int, dockHeight: Int): Boolean =
        target != null && target.bottom > height - insetBottom - dockHeight && target.top < height - insetBottom

    /** A person talking comes first, then Vela talking, then Vela working. */
    fun mood(listening: Boolean, speaking: Boolean, busy: Boolean): BubbleMood = when {
        listening -> BubbleMood.Listening
        speaking -> BubbleMood.Speaking
        busy -> BubbleMood.Thinking
        else -> BubbleMood.Ready
    }

    /**
     * What a tap on the bubble does: [TapAction.Listen] at once, unless it is the second tap within [DOUBLE_TAP_MS] or Vela
     * cannot listen from here (no ear service, no microphone permission): then [TapAction.Open].
     */
    fun tapAction(sinceLastTapMs: Long, earOpen: Boolean, micAllowed: Boolean): TapAction = when {
        sinceLastTapMs in 0..DOUBLE_TAP_MS -> TapAction.Open
        !earOpen || !micAllowed -> TapAction.Open
        else -> TapAction.Listen
    }

    const val DOUBLE_TAP_MS = 320L

    /** The bubble's centre ([cx], [cy]) is close enough to the ✕ target's centre ([tx], [ty]) to be let go there. */
    fun overTarget(cx: Float, cy: Float, tx: Float, ty: Float, reach: Float): Boolean = hypot(cx - tx, cy - ty) <= reach
}

/**
 * The floating Vela over other apps while it keeps listening: tap to talk right away, tap twice to open Vela, drag it along the edge, drop it on the ✕
 * at the bottom or hold it to turn listening off. An accessibility overlay, so it needs no extra permission; without the
 * accessibility service only the notification is left. Main thread.
 */
internal class VelaBubble(private val app: MikaApp, private val talk: VelaTalk) {
    private var service: ScreenAccessibility? = null
    private var window: OverlayWindow? = null
    private var target: OverlayWindow? = null
    private var dock = CapsuleDock(DockSide.Right, START_FRACTION)
    private var x = 0
    private var y = 0
    private val main = Handler(Looper.getMainLooper())

    var mood by mutableStateOf(BubbleMood.Ready)
        private set
    var overTarget by mutableStateOf(false)
        private set

    fun start(scope: CoroutineScope) {
        val listening = combine(talk.hold.state, snapshotFlow { talk.live.listening }) { h, l -> l || h is HoldToTalk.State.Listening }.distinctUntilChanged()
        scope.launch {
            combine(app.foreground.visible, VelaEar.openState, ScreenAccessibility.instance, snapshotFlow { app.stage.dockShown }, listening) { f, e, s, d, l ->
                s to BubbleRules.mark(f, e, s != null, d, l)
            }.distinctUntilChanged().collect { (s, m) -> render(s, m) }
        }
        scope.launch {
            // the chat is only built once Vela has been opened, and the ear is only ever opened from there
            VelaEar.openState.first { it }
            val vm = app.chat
            val phone = combine(app.reflex.systemSpeaking, snapshotFlow { talk.live.view?.phase }) { p, live -> p to live }
            combine(listening, phone, vm.voice, vm.ui, app.taskState.velaWork(appNames(app))) { l, (own, live), voice, ui, w ->
                BubbleRules.mood(l, own || live == com.wangzan101.mika.velahub.live.LivePhase.Speaking || voice is VoicePlayback.Playing, live == com.wangzan101.mika.velahub.live.LivePhase.Thinking || w.running || ui.exchanges.lastOrNull()?.status == ExchangeStatus.Working)
            }.distinctUntilChanged().collect { mood = it }
        }
    }

    private fun render(a11y: ScreenAccessibility?, mark: AwayMark) {
        if (service !== a11y) {
            // the windows of a service that went away went with it
            service = a11y
            window = null
            target = null
        }
        if (mark == AwayMark.Pill) ListeningPill.show(app) else ListeningPill.hide()
        if (mark == AwayMark.Bubble) show() else hide()
    }

    private fun show() {
        if (window?.isOpen == true) return
        val host = service?.overlays() ?: return
        window = host.open(OverlayPlacement(Gravity.TOP or Gravity.START, x, y)) { BubbleFace(this) }?.also {
            it.draggable(drag)
            it.holdable(hold, HOLD_MS)
        }
        place()
    }

    private fun hide() {
        window?.close()
        window = null
        closeTarget()
    }

    fun open() = app.stage.openVela()

    private var lastTap = 0L

    /**
     * One tap: listen right now over the app in front, no "Vela ơi" needed (stops Vela talking, or sends what was said if it
     * was already listening). A second tap soon after opens Vela, where the same turn simply goes on.
     */
    fun tap() {
        val now = SystemClock.uptimeMillis()
        val action = BubbleRules.tapAction(now - lastTap, VelaEar.open,
            app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        lastTap = if (action == TapAction.Open) 0L else now
        when (action) {
            TapAction.Listen -> talk.mic()
            TapAction.Open -> open()
        }
    }

    fun off() {
        hide()
        talk.off(spoken = true)
    }

    private fun px(dp: Int): Int = (dp * (service as? Context ?: app).resources.displayMetrics.density).roundToInt()

    private fun area(): DockArea? {
        val a = service?.overlays()?.area() ?: return null
        return DockArea.of(a, margin = px(EDGE_DP), gap = px(GAP_DP), room = px((BOX_DP - DISC_DP) / 2))
    }

    private fun place() {
        val a = area() ?: return
        val size = px(BOX_DP)
        x = CapsuleDocking.dockedX(dock.side, a, size)
        y = CapsuleDocking.y(dock.fraction, a, size)
        window?.place(OverlayPlacement(Gravity.TOP or Gravity.START, x, y))
    }

    /** Where the ✕ target's centre is, in screen pixels. */
    private fun targetCentre(): Pair<Float, Float>? {
        val a = service?.overlays()?.area() ?: return null
        return a.width / 2f to (a.height - maxOf(a.insetBottom, a.gestureBottom) - px(TARGET_GAP_DP) - px(TARGET_BOX_DP) / 2f)
    }

    private fun openTarget() {
        if (target?.isOpen == true) return
        val a = service?.overlays()?.area() ?: return
        target = service?.overlays()?.open(
            OverlayPlacement(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, maxOf(a.insetBottom, a.gestureBottom) + px(TARGET_GAP_DP)),
            touchable = false,
        ) { DropTarget(this) }
    }

    private fun closeTarget() {
        target?.close()
        target = null
        overTarget = false
    }

    private val drag = object : OverlayDrag {
        private var x0 = 0
        private var y0 = 0

        override fun start() {
            x0 = x
            y0 = y
            openTarget()
        }

        override fun move(dx: Float, dy: Float) {
            val a = area() ?: return
            val size = px(BOX_DP)
            x = CapsuleDocking.dragX(x0 + dx.roundToInt(), a, size)
            y = CapsuleDocking.fitY(y0 + dy.roundToInt(), a, size)
            window?.place(OverlayPlacement(Gravity.TOP or Gravity.START, x, y))
            val t = targetCentre()
            overTarget = t != null && BubbleRules.overTarget(x + size / 2f, y + size / 2f, t.first, t.second, px(TARGET_REACH_DP).toFloat())
        }

        override fun end(dx: Float, dy: Float) {
            move(dx, dy)
            val drop = overTarget
            closeTarget()
            if (drop) {
                main.post(::off)
                return
            }
            val a = area() ?: return
            val size = px(BOX_DP)
            dock = CapsuleDocking.release(x, y, size, size, a)
            place()
        }
    }

    private val hold = object : OverlayHold {
        // the window is taken away after this touch is over, not in the middle of it
        override fun start(rawX: Float, rawY: Float) { main.post(::off) }
        override fun move(rawX: Float, rawY: Float) = Unit
        override fun end(rawX: Float, rawY: Float) = Unit
        override fun cancel() = Unit
    }

    internal companion object {
        /** The visible disc: big enough for an unsteady finger. */
        const val DISC_DP = 68
        /** The window, with room around the disc for its shadow and the listening ring. */
        const val BOX_DP = 92
        const val EDGE_DP = 6
        const val GAP_DP = 24
        const val TARGET_BOX_DP = 84
        const val TARGET_GAP_DP = 32
        const val TARGET_REACH_DP = 80
        const val HOLD_MS = 700L
        const val START_FRACTION = 0.62f
    }
}

private val BubbleOrange = Color(0xFFF4511E)
private val BubbleInk = Color(0xFF15171A)

@Composable
private fun BubbleFace(b: VelaBubble) {
    val context = LocalContext.current
    val still = remember { animationsOff(context) }
    val mood = b.mood
    val loop = rememberInfiniteTransition(label = "bubble")
    val pulse by loop.animateFloat(
        0f, 1f, infiniteRepeatable(tween(if (mood == BubbleMood.Speaking) 650 else 1_300, easing = LinearEasing)), label = "pulse",
    )
    val turn by loop.animateFloat(0f, 360f, infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    val open = stringResource(R.string.vela_bubble_open)
    val talkLabel = stringResource(R.string.vela_bubble_tap_talk)
    val view = LocalView.current
    val offLabel = stringResource(R.string.vela_bubble_off)
    val state = stringResource(
        when (mood) {
            BubbleMood.Ready -> R.string.vela_bubble_ready
            BubbleMood.Listening -> R.string.vela_listening
            BubbleMood.Thinking -> R.string.vela_bubble_thinking
            BubbleMood.Speaking -> R.string.vela_bubble_speaking
        },
    )
    Box(Modifier.size(VelaBubble.BOX_DP.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(VelaBubble.BOX_DP.dp)) {
            val disc = VelaBubble.DISC_DP.dp.toPx() / 2f
            val most = size.minDimension / 2f
            when (mood) {
                BubbleMood.Listening, BubbleMood.Speaking -> {
                    // sound going out: a ring that grows from the disc and fades
                    val p = if (still) .5f else pulse
                    drawCircle(BubbleOrange.copy(alpha = .55f * (1f - p)), radius = disc + (most - disc) * p)
                }
                BubbleMood.Thinking -> {
                    val r = disc + 4.dp.toPx()
                    drawArc(
                        BubbleOrange, startAngle = if (still) -90f else turn, sweepAngle = 110f, useCenter = false,
                        topLeft = Offset(center.x - r, center.y - r), size = Size(2 * r, 2 * r),
                        style = Stroke(4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                BubbleMood.Ready -> Unit
            }
        }
        Box(
            Modifier.size(VelaBubble.DISC_DP.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(Color.White)
                .border(if (mood == BubbleMood.Ready) 2.dp else 4.dp, if (mood == BubbleMood.Ready) BubbleInk else BubbleOrange, CircleShape)
                .semantics {
                    stateDescription = state
                    customActions = listOf(
                        CustomAccessibilityAction(open) { b.open(); true },
                        CustomAccessibilityAction(offLabel) { b.off(); true },
                    )
                }
                .clickable(onClickLabel = talkLabel) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    b.tap()
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.vela_mark), open, Modifier.size(46.dp))
        }
    }
}

@Composable
private fun DropTarget(b: VelaBubble) {
    val hot = b.overTarget
    val disc by animateDpAsState(if (hot) VelaBubble.TARGET_BOX_DP.dp else 64.dp, label = "target")
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.vela_bubble_drop_off), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(BubbleInk.copy(alpha = .85f)).padding(horizontal = 14.dp, vertical = 6.dp),
        )
        Box(Modifier.size(VelaBubble.TARGET_BOX_DP.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(disc).clip(CircleShape).background(if (hot) BubbleOrange else BubbleInk.copy(alpha = .85f)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(26.dp)) {
                    val w = 4.dp.toPx()
                    drawLine(Color.White, Offset(0f, 0f), Offset(size.width, size.height), w, StrokeCap.Round)
                    drawLine(Color.White, Offset(size.width, 0f), Offset(0f, size.height), w, StrokeCap.Round)
                }
            }
        }
    }
}
