package com.wangzan101.mika.velahub.orb

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.voice.HoldToTalk
import com.wangzan101.mika.ui.theme.animationsOff

/** The full-screen, untouchable layer with the travelling light. */
@Composable
internal fun StageLight(stage: VelaStage) {
    val motion = stage.motion
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(motion.alive) {
        var last = 0L
        while (motion.alive) withFrameNanos { t ->
            motion.step(if (last == 0L) 0f else ((t - last) / 1e9f).coerceAtMost(.05f))
            last = t
            frame.longValue = t
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        frame.longValue
        light(motion)
    }
}

private val Warm = Color(0xFFFF5A36)
private val Cool = Color(0xFFFFB27A)
private val Deep = Color(0xFFB3261E)
private val Ink = Color(0xFF15171A)
private val Glow = Color(0xFFFFD9C7)

private fun DrawScope.light(m: StageMotion) {
    val u = density
    aura(m.aura)
    m.streak?.let { s ->
        // three soft dashes run the way the page moves
        val k = s.age / StageMotion.STREAK_S
        val fade = (if (k < .25f) k / .25f else 1f - (k - .25f) / .75f).coerceIn(0f, 1f)
        val h = s.bottom - s.top
        val cx = (s.left + s.right) / 2f
        val ease = 1f - (1f - k) * (1f - k)
        for (i in -1..1) {
            val y0 = s.top + h * (if (s.down) .72f - .42f * ease else .28f + .42f * ease) + i * 6f * u
            val len = h * .16f
            drawLine(
                Brush.verticalGradient(listOf(Warm.copy(alpha = 0f), Warm.copy(alpha = .55f * fade), Cool.copy(alpha = 0f)), y0, y0 + len),
                Offset(cx + i * 26f * u, y0), Offset(cx + i * 26f * u, y0 + len), 5f * u, StrokeCap.Round,
            )
        }
    }
    m.bar?.let { b ->
        // the field being written glows, light running along it from the first letter to the last
        val k = b.age / StageMotion.BAR_S
        val fade = (if (k < .15f) k / .15f else 1f - (k - .15f) / .85f).coerceIn(0f, 1f)
        val w = (b.right - b.left).coerceAtLeast(1f)
        val head = b.left + w * (k * 1.5f - .25f)
        drawRoundRect(
            Brush.horizontalGradient(listOf(Cool.copy(alpha = .15f * fade), Warm.copy(alpha = .95f * fade), Cool.copy(alpha = .15f * fade)), head - w * .4f, head + w * .4f),
            Offset(b.left, b.top), Size(w, b.bottom - b.top), CornerRadius(12f * u), style = Stroke(3f * u),
        )
    }
    m.mark?.let { k ->
        // an oval drawn around the button, never over it: white outside so that it shows on every colour (after Freedive's PipMarks)
        val come = (k.age / .135f).coerceAtMost(1f)
        val breath = 1f + .5f * (1f + kotlin.math.sin(k.age * 5.2f))
        val pad = (6f + 3f * breath) * u + (1f - come) * 22f * u
        val at = Offset(k.left - pad * 1.5f, k.top - pad)
        val box = Size(k.right - k.left + pad * 3f, k.bottom - k.top + pad * 2f)
        val round = CornerRadius(minOf(box.height / 2f, 40f * u))
        drawRoundRect(Color.White, at, box, round, alpha = come, style = Stroke(9f * u))
        drawRoundRect(Warm, at, box, round, alpha = come, style = Stroke(5f * u))
    }
    m.rings.forEach { r ->
        val k = r.age / r.life
        val out = 1f - (1f - k) * (1f - k) * (1f - k)
        val radius = r.reach * u * .42f * (.18f + .82f * out)
        val a = (1f - k) * r.strength
        drawCircle(Brush.radialGradient(.55f to Color.Transparent, .86f to Warm.copy(alpha = .30f * a), 1f to Color.Transparent, center = Offset(r.x, r.y), radius = radius * 1.12f), radius * 1.12f, Offset(r.x, r.y))
        drawCircle(Warm.copy(alpha = .85f * a), radius, Offset(r.x, r.y), style = Stroke((3.4f - 2.2f * k) * u))
    }
    if (m.shown <= 0f || m.x.isNaN()) return
    m.target?.let { t ->
        // the spot about to be touched: a ring closes in on it as the light comes near, the way an eye goes first
        val near = t[2]
        drawCircle(Warm.copy(alpha = .75f * near * m.shown), (46f - 26f * near) * u, Offset(t[0], t[1]), style = Stroke((1.4f + 1.4f * near) * u))
    }
    // one tapering ribbon, not a row of dots
    for (i in 1 until m.trail.size) {
        val p = m.trail[i - 1]
        val n = m.trail[i]
        val f = 1f - m.fade(n)
        drawLine(Warm.copy(alpha = .34f * f * f * m.shown), Offset(p[0], p[1]), Offset(n[0], n[1]), (2f + 17f * f) * u, StrokeCap.Round)
    }
    val at = Offset(m.x, m.y)
    val r = 17f * u * m.press
    drawCircle(Brush.radialGradient(0f to Warm.copy(alpha = .42f * m.shown), 1f to Color.Transparent, center = at, radius = r * 2.7f), r * 2.7f, at)
    drawCircle(Ink.copy(alpha = .22f * m.shown), r, at + Offset(0f, 3f * u * m.press))
    drawCircle(Brush.radialGradient(0f to Glow, .50f to Warm, 1f to Deep, center = at - Offset(r * .34f, r * .40f), radius = r * 1.6f), r, at, alpha = m.shown)
    drawCircle(Color.White, r, at, alpha = .92f * m.shown, style = Stroke(2.2f * u))
    drawOval(Color.White, at - Offset(r * .58f, r * .66f), Size(r * .62f, r * .36f), alpha = .70f * m.shown)
}

/** Warm light along the four edges: says at a glance, also from across a room, that Vela is using the phone. */
private fun DrawScope.aura(a: Float) {
    if (a <= 0f) return
    val side = 16.dp.toPx() * (.6f + .4f * a)
    val ends = 26.dp.toPx() * (.6f + .4f * a)
    val c = Warm.copy(alpha = .62f * a)
    val w = size.width
    val h = size.height
    drawRect(Brush.horizontalGradient(listOf(c, Color.Transparent), 0f, side), size = Size(side, h))
    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, c), w - side, w), Offset(w - side, 0f), Size(side, h))
    drawRect(Brush.verticalGradient(listOf(c, Color.Transparent), 0f, ends), size = Size(w, ends))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, c), h - ends, h), Offset(0f, h - ends), Size(w, ends))
}

/** The dock: orb, one sentence, and either a stop button or the two answers to a question. */
@Composable
internal fun StageDock(stage: VelaStage) {
    val context = LocalContext.current
    val still = remember { animationsOff(context) }
    MikaTheme(dark = false, reduceMotion = still) {
        val visible = remember { MutableTransitionState(false) }
        SideEffect { visible.targetState = stage.dockShown }
        val view = stage.view
        AnimatedVisibility(
            visible,
            enter = slideInVertically(spring(.78f, 320f)) { it } + fadeIn(tween(160)) + scaleIn(spring(.78f, 320f), .86f),
            exit = slideOutVertically(tween(220)) { it / 2 } + fadeOut(tween(200)) + scaleOut(tween(220), .94f),
        ) {
            if (view != null) DockCard(view, still, stage)
        }
    }
}

@Composable
private fun DockCard(view: DockView, still: Boolean, stage: VelaStage) {
    val talk = stage.talk
    val ear by talk.hold.state.collectAsState()
    val hearing = ear as? HoldToTalk.State.Listening
    val words = hearing?.let { listOf(talk.begun, it.stable + it.tail).filter(String::isNotBlank).joinToString(" ") }.orEmpty()
    val shape = RoundedCornerShape(34.dp)
    Column(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xFFF7F5F2), Color(0xFFE3E4E7))), shape)
            .border(1.dp, Color.White, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VelaOrb(if (hearing != null) OrbMood.Listening else view.mood, { (talk.hold.state.value as? HoldToTalk.State.Listening)?.level ?: 0f }, still, Modifier.size(68.dp))
            AnimatedContent(
                words.ifEmpty { view.text }, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                transitionSpec = {
                    (fadeIn(tween(220, 60)) + slideInVertically(tween(260)) { it / 3 }) togetherWith (fadeOut(tween(120)) + slideOutVertically(tween(160)) { -it / 4 }) using SizeTransform(clip = false) { _, _ -> snap() }
                }, label = "dock-text",
            ) { text ->
                Text(
                    text, style = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium, color = VelaInk),
                    maxLines = if (view.need == null) 3 else 7, overflow = TextOverflow.Ellipsis,
                )
            }
            if (view.stoppable && view.need == null) PillButton("Dừng", VelaRed, Color.White, stage::stop)
        }
        view.need?.let { need ->
            if (need is VelaNeed.Ask) need.options.take(3).forEach { PillButton(it, Color.White, VelaInk, { talk.pick(need, it) }, Modifier.fillMaxWidth()) }
            else AnswerButtons(need, talk.lean, talk.cue, still, Color.White, { talk.press(need, true) }, { talk.press(need, false) }, Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
        }
    }
}
