package com.wangzan101.mika.velahub.orb

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val VelaInk = Color(0xFF16171A)
internal val VelaInkSoft = Color(0xFF5B5D63)
/** Dark enough for white text on it (4.6:1). */
internal val VelaRed = Color(0xFFD63A17)
/** The microphone, as in the reference; its icon is large, so the brighter tone is still clear. */
internal val VelaMicRed = Color(0xFFF4512C)
internal val VelaGrey = Color(0xFFDCDDE1)

/** A wide, tall button with one short label. */
@Composable
internal fun PillButton(label: String, fill: Color, ink: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .95f else 1f, spring(.6f, 700f), label = "pill")
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(30.dp)).background(fill)
            .clickable(touch, null, role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, color = ink, textAlign = TextAlign.Center))
    }
}

/** One of the two round buttons. [level] (read while drawing) sends a soft ring out around it. */
@Composable
internal fun RoundButton(
    icon: ImageVector, label: String, fill: Color, ink: Color, onClick: () -> Unit,
    modifier: Modifier = Modifier, level: () -> Float = { 0f },
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .90f else 1f, spring(.5f, 600f), label = "round")
    val ring by animateFloatAsState(level(), spring(.7f, 260f), label = "ring")
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .drawBehind {
                if (ring > .01f) {
                    drawCircle(fill.copy(alpha = .20f), size.minDimension / 2f * (1f + .42f * ring))
                    drawCircle(fill.copy(alpha = .14f), size.minDimension / 2f * (1f + .78f * ring))
                }
            }
            .size(84.dp).clip(CircleShape).background(fill)
            .clickable(touch, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(36.dp), tint = ink) }
}

/**
 * The two answers to a question, moving with the conversation: the one Vela is naming swells and glows ([cue]), the one a
 * person is heard saying leans forward ([lean]), and the chosen one opens over the other with a tick before it is done.
 */
@Composable
internal fun AnswerButtons(
    need: VelaNeed, lean: Lean?, cue: Boolean?, still: Boolean, quiet: Color, onYes: () -> Unit, onNo: () -> Unit, modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Answer(noLabel(need), false, lean, cue, still, quiet, VelaInk, onNo)
        Answer(yesLabel(need), true, lean, cue, still, VelaRed, Color.White, onYes)
    }
}

@Composable
private fun RowScope.Answer(label: String, mine: Boolean, lean: Lean?, cue: Boolean?, still: Boolean, fill: Color, ink: Color, onClick: () -> Unit) {
    val chosen = lean?.yes == mine && lean.sure
    val heard = lean?.yes == mine && !lean.sure
    val passed = lean != null && lean.yes != mine
    val named = cue == mine && lean == null
    val move = if (still) snap<Float>() else spring(.62f, 260f)
    val width by animateFloatAsState(if (chosen) 2.1f else if (passed && lean?.sure == true) .62f else 1f, if (still) snap() else spring(.80f, 240f), label = "width")
    val swell by animateFloatAsState(if (named || heard) 1.07f else if (chosen) 1.03f else if (passed) .95f else 1f, move, label = "swell")
    val fade by animateFloatAsState(if (passed) (if (lean?.sure == true) .25f else .55f) else 1f, tween(220), label = "fade")
    val glow by animateFloatAsState(if (named || heard || chosen) 1f else 0f, tween(if (named) 180 else 320), label = "glow")
    val sweep by animateFloatAsState(if (chosen) 1f else 0f, if (chosen && !still) tween(VelaTalk.SETTLE_MS.toInt(), easing = FastOutSlowInEasing) else snap(), label = "sweep")
    val shine = if (mine) VelaMicRed else VelaInk
    Box(
        Modifier.weight(width).graphicsLayer { scaleX = swell; scaleY = swell; alpha = fade }
            .drawBehind {
                if (glow <= 0f) return@drawBehind
                // rings of light round the button, widest first
                for (i in 3 downTo 1) {
                    val out = i * 5.dp.toPx() * glow
                    drawRoundRect(shine.copy(alpha = .13f * glow), Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(size.height / 2 + out))
                }
            }
            .height(64.dp).clip(CircleShape).background(fill)
            .drawBehind {
                if (sweep > 0f && sweep < 1f) {
                    val x = size.width * (sweep * 1.5f - .25f)
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, (if (mine) Color.White else VelaMicRed).copy(alpha = .38f), Color.Transparent), x - size.width * .25f, x + size.width * .25f))
                }
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (sweep > 0f) Canvas(Modifier.padding(end = 10.dp).size(22.dp)) {
                // a tick that draws itself
                val k = ((sweep - .15f) / .6f).coerceIn(0f, 1f)
                val a = Offset(size.width * .08f, size.height * .54f); val b = Offset(size.width * .38f, size.height * .84f); val c = Offset(size.width * .94f, size.height * .18f)
                val w = 3.4.dp.toPx()
                val first = (k / .4f).coerceAtMost(1f); val second = ((k - .4f) / .6f).coerceIn(0f, 1f)
                if (mine) {
                    drawLine(ink, a, a + (b - a) * first, w, StrokeCap.Round)
                    if (second > 0f) drawLine(ink, b, b + (c - b) * second, w, StrokeCap.Round)
                } else {
                    val p = size.width * .14f; val q = size.width * .86f
                    drawLine(ink, Offset(p, p), Offset(p + (q - p) * first, p + (q - p) * first), w, StrokeCap.Round)
                    if (second > 0f) drawLine(ink, Offset(q, p), Offset(q - (q - p) * second, p + (q - p) * second), w, StrokeCap.Round)
                }
            }
            Text(label, style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ink), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
        }
    }
}
