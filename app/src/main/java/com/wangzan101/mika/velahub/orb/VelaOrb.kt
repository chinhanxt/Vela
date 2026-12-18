package com.wangzan101.mika.velahub.orb

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * How a mood looks. Colours: [top] upper right, [left] left side, [low] lower left, [core] the light inside.
 * [energy] is how fast the colours drift, [swirl] how far they wind round the centre, [pulse] how strongly waves travel
 * outward, [size] the radius relative to rest.
 */
private class OrbLook(
    val top: Color, val left: Color, val low: Color, val core: Color,
    val energy: Float, val swirl: Float, val pulse: Float, val size: Float,
)

/** Orange and white throughout; a mood shows in warmth, speed and size, and only trouble lets the colour fade. */
private fun look(mood: OrbMood): OrbLook = when (mood) {
    OrbMood.Idle -> OrbLook(Color(0xFFFF6A2B), Color(0xFFFFC39C), Color(0xFFF4511E), Color(0xFFFFFFFF), .34f, .30f, 0f, 1f)
    OrbMood.Listening -> OrbLook(Color(0xFFFF5A1F), Color(0xFFFFD2B0), Color(0xFFF0420F), Color(0xFFFFFFFF), .80f, .45f, .12f, 1.05f)
    OrbMood.Thinking -> OrbLook(Color(0xFFFF7A38), Color(0xFFFFB684), Color(0xFFE8430F), Color(0xFFFFF9F4), 1.70f, 1.60f, 0f, .92f)
    OrbMood.Speaking -> OrbLook(Color(0xFFFF6428), Color(0xFFFFDCC2), Color(0xFFF4511E), Color(0xFFFFFFFF), .80f, .60f, .60f, 1.05f)
    OrbMood.Acting -> OrbLook(Color(0xFFFF5E22), Color(0xFFFFC296), Color(0xFFE23C0A), Color(0xFFFFFFFF), 1.30f, 1.20f, .80f, .97f)
    OrbMood.NeedsYou -> OrbLook(Color(0xFFFF8A3D), Color(0xFFFFE0C0), Color(0xFFF76320), Color(0xFFFFFFFF), .50f, .30f, .40f, 1.03f)
    OrbMood.Trouble -> OrbLook(Color(0xFFE9B9A0), Color(0xFFF6E6DC), Color(0xFFC99880), Color(0xFFFFFFFF), .16f, .15f, 0f, .92f)
}

/**
 * The orb between two frames. Every value chases its target with its own time constant, so any mood can interrupt any other
 * mid-way without a jump. The voice level rises fast and falls slowly: syllables register at once, short pauses don't blink.
 */
internal class OrbMotion(mood: OrbMood) {
    private val from = look(mood)
    var phase = 0f; private set
    var wave = 0f; private set
    var turn = 0f; private set
    var level = 0f; private set
    var swirl = from.swirl; private set
    var pulse = from.pulse; private set
    var size = from.size; private set
    private var energy = from.energy
    private var clock = 0f
    val colors = FloatArray(12).also { fill(it, from) }
    private val goal = FloatArray(12)

    fun step(dt: Float, mood: OrbMood, voice: Float, still: Boolean) {
        val to = look(mood)
        clock += dt
        val input = when {
            still -> 0f
            mood == OrbMood.Speaking -> murmur(clock)
            mood == OrbMood.Listening -> voice.coerceIn(0f, 1f)
            else -> 0f
        }
        level += (input - level) * ease(dt, if (input > level) .05f else .30f)
        energy += (to.energy - energy) * ease(dt, .35f)
        swirl += (to.swirl - swirl) * ease(dt, .55f)
        pulse += (to.pulse - pulse) * ease(dt, .40f)
        size += (to.size - size) * ease(dt, .28f)
        fill(goal, to)
        val blend = ease(dt, .38f)
        for (i in colors.indices) colors[i] += (goal[i] - colors[i]) * blend
        if (still) return
        phase = wrap(phase + dt * (energy + level * .9f), PERIOD)
        turn = wrap(turn + dt * energy * .55f, 2f * PI.toFloat())
        wave = wrap(wave + dt * (2.2f + energy * 2f), 2f * PI.toFloat())
    }

    private fun fill(out: FloatArray, look: OrbLook) {
        listOf(look.top, look.left, look.low, look.core).forEachIndexed { i, c ->
            out[i * 3] = c.red; out[i * 3 + 1] = c.green; out[i * 3 + 2] = c.blue
        }
    }

    companion object {
        /** The noise repeats after this much phase (see the shader), so a long session never loses float precision. */
        const val PERIOD = 64f

        fun ease(dt: Float, tau: Float): Float = 1f - exp(-dt / tau)

        private fun wrap(v: Float, at: Float) = if (v >= at) v - at else v

        /** A speech-like rise and fall for Vela's own voice: the player does not report its loudness. */
        fun murmur(t: Float): Float {
            val syllable = .5f + .5f * sin(t * 13.7f + sin(t * 3.1f) * 1.8f)
            val phrase = .55f + .45f * sin(t * 1.9f + .7f)
            return (syllable * phrase).coerceIn(0f, 1f) * .75f
        }
    }
}

/**
 * The orb. [level] is read once per frame, outside composition; each frame only redraws this one canvas.
 * It draws at full rate while something happens and at half rate at rest, and stops entirely when the screen is hidden.
 */
@Composable
internal fun VelaOrb(mood: OrbMood, level: () -> Float, reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val now by rememberUpdatedState(mood)
    val voice by rememberUpdatedState(level)
    val motion = remember { OrbMotion(mood) }
    val frame = remember { mutableLongStateOf(0L) }
    val painter = remember { orbPainter() }
    LaunchedEffect(reduceMotion) {
        var last = 0L
        var skip = false
        while (true) withFrameNanos { t ->
            val calm = now == OrbMood.Idle || now == OrbMood.Trouble
            skip = calm && !skip
            if (!skip) {
                val dt = if (last == 0L) 0f else ((t - last) / 1e9f).coerceAtMost(.05f)
                last = t
                motion.step(dt, now, voice(), reduceMotion)
                frame.longValue = t
            }
        }
    }
    // a soft picture needs few pixels: it is computed at half size and enlarged, which is a quarter of the work
    Layout({
        Canvas(Modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            frame.longValue
            painter(this, motion)
        }
    }, modifier) { parts, room ->
        val w = room.maxWidth
        val h = room.maxHeight
        val drawn = parts.first().measure(Constraints.fixed((w + 1) / 2, (h + 1) / 2))
        layout(w, h) {
            drawn.placeWithLayer(0, 0) {
                scaleX = 2f; scaleY = 2f
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** Radius of the orb at rest relative to half of its canvas; the rest is room for waves and glow. */
internal const val ORB_REST = .60f

private fun orbPainter(): DrawScope.(OrbMotion) -> Unit {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { return shaderPainter() }
    return { blobs(it) }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun shaderPainter(): DrawScope.(OrbMotion) -> Unit {
    val shader = RuntimeShader(ORB_SHADER)
    return { m ->
        shader.setFloatUniform("uSize", size.width, size.height)
        shader.setFloatUniform("uWave", m.wave)
        shader.setFloatUniform("uTurn", m.turn)
        shader.setFloatUniform("uLevel", m.level)
        shader.setFloatUniform("uSwirl", m.swirl)
        shader.setFloatUniform("uPulse", m.pulse)
        shader.setFloatUniform("uRadius", ORB_REST * m.size)
        val c = m.colors
        shader.setFloatUniform("uTop", c[0], c[1], c[2])
        shader.setFloatUniform("uLeft", c[3], c[4], c[5])
        shader.setFloatUniform("uLow", c[6], c[7], c[8])
        shader.setFloatUniform("uCore", c[9], c[10], c[11])
        drawRect(ShaderBrush(shader))
    }
}

/** Android 10–12 have no runtime shaders: the same colours as soft discs, moving the same way. */
private fun DrawScope.blobs(m: OrbMotion) {
    val r = min(size.width, size.height) / 2f * ORB_REST * m.size * (1f + m.level * .10f)
    val mid = Offset(size.width / 2f, size.height / 2f)
    fun color(i: Int, a: Float) = Color(m.colors[i * 3].coerceIn(0f, 1f), m.colors[i * 3 + 1].coerceIn(0f, 1f), m.colors[i * 3 + 2].coerceIn(0f, 1f), a)
    fun disc(i: Int, angle: Float, reach: Float, radius: Float, alpha: Float) {
        val at = mid + Offset(cos(angle), sin(angle)) * (r * reach)
        drawCircle(Brush.radialGradient(0f to color(i, alpha), .55f to color(i, alpha * .75f), 1f to color(i, 0f), center = at, radius = radius), radius, at)
    }
    val sway = sin(m.phase * 2f * PI.toFloat() / 16f) * (.3f + m.swirl * .4f)
    disc(0, 0f, 0f, r * 1.16f, .95f)
    disc(1, PI.toFloat() + sway, .40f, r * .82f, .95f)
    disc(2, 2.25f + sway, .52f, r * .78f, .95f)
    disc(3, -.9f - sway, .05f, r * .60f, .95f)
}

/**
 * A ball of orange glass with light inside: five petals of white and orange turn both ways over each other round a glowing
 * core, the glass is paler toward the light and carries a thin bright rim. The voice opens the petals, feeds the core and
 * pushes the edge outward; uPulse sends thin rings past it.
 */
private const val ORB_SHADER = """
uniform float2 uSize;
uniform float uWave;
uniform float uTurn;
uniform float uLevel;
uniform float uSwirl;
uniform float uPulse;
uniform float uRadius;
uniform float3 uTop;
uniform float3 uLeft;
uniform float3 uLow;
uniform float3 uCore;

float hash(float2 p) {
    float3 q = fract(float3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float3 petal(float3 under, float2 p, float angle, float seed, float3 tint, float amount) {
    float c = cos(angle);
    float s = sin(angle);
    float u = c * p.x + s * p.y;
    float v = c * p.y - s * p.x + 0.22 * u * u - 0.04;
    float reach = 0.40 + 0.07 * sin(uTurn * 2.0 + seed * 1.7) + 0.08 * uLevel;
    float wide = 0.38 + 0.05 * sin(uTurn * 3.0 + seed * 2.3) + 0.05 * uLevel;
    float side = v / wide;
    float e = length(float2((u - reach) / 0.60, side));
    float inside = 1.0 - smoothstep(0.90, 1.04, e);
    float lit = min(e, 1.0);
    return mix(under, tint, inside * (0.14 + 0.86 * lit * lit * smoothstep(-1.0, 0.9, side)) * amount);
}

half4 main(float2 at) {
    float2 q = (at - 0.5 * uSize) / (0.5 * min(uSize.x, uSize.y));
    float r = length(q);
    if (r >= 1.0) return half4(0.0);
    float2 dir = q / max(r, 0.0001);
    float around = atan(dir.y, dir.x);

    float edge = uRadius * (1.0 + 0.08 * uLevel + uLevel * (0.026 * sin(3.0 * around + uTurn * 2.0) + 0.018 * sin(5.0 * around - uTurn * 3.0)));
    float d = r / edge;
    float body = (1.0 - smoothstep(0.94, 1.03, d)) * (1.0 - 0.10 * smoothstep(0.55, 0.95, d));
    float halo = (0.30 + 0.15 * uLevel) * exp(-5.5 * max(d - 1.0, 0.0)) * smoothstep(1.0, 0.78, r);
    float ring = 0.5 + 0.5 * sin(r * 26.0 - uWave);
    ring = pow(ring, 9.0) * uPulse * smoothstep(1.06, 1.24, d) * smoothstep(1.0, 0.74, r) * 0.42;

    float3 color = uTop;
    if (body > 0.0) {
        float k = min(d, 1.0);
        float2 p = q / edge;
        float light = -p.y * 0.75 - p.x * 0.60;
        color = mix(color, uLow, smoothstep(-0.25, 1.05, p.y * 0.9 + p.x * 0.25) * 0.85);
        color = mix(color, uLeft, smoothstep(-0.15, 1.05, light) * 0.95);
        color = mix(color, uCore, smoothstep(0.35, 1.25, light) * 0.80);

        float wind = uSwirl * (1.0 - k) * 0.5;
        color = petal(color, p, uTurn + wind, 0.0, uCore, 0.80);
        color = petal(color, p, 1.2566 - uTurn + wind, 1.0, uLow, 0.85);
        color = petal(color, p, 2.5133 + uTurn + wind, 2.0, uLeft, 0.70);
        color = petal(color, p, 3.7699 - uTurn + wind, 3.0, uCore, 0.72);
        color = petal(color, p, 5.0265 + uTurn + wind, 4.0, uLow, 0.75);

        float g = k * k * (1.0 + 0.16 * sin(around * 5.0 + uTurn * 2.0) * smoothstep(0.0, 0.5, k));
        float glow = 0.92 * exp(-g / (0.042 + 0.05 * uLevel)) + 0.52 * exp(-g / (0.17 + 0.12 * uLevel));
        color = mix(color, uCore, min(glow, 1.0));

        float z = 1.0 - sqrt(1.0 - k * k);
        float rim = z * z * z * (0.22 + 0.75 * max(-dir.y * 0.8 - dir.x * 0.5, 0.0) + 0.45 * max(dir.y * 0.75 + dir.x * 0.55, 0.0));
        color = mix(color, uCore, min(rim, 1.0));
        float2 shine = float2((p.x + 0.34) / 0.34, (p.y + 0.66) / 0.13 + (p.x + 0.34) * 2.65);
        color = mix(color, uCore, 0.45 * exp(-1.6 * dot(shine, shine)));
    }
    // past the glass only the glow is left, and that is plain orange
    color = mix(uTop, color, clamp(body * 1.12, 0.0, 1.0));
    float alpha = clamp(max(body, halo) + ring, 0.0, 1.0);
    // one step of grain hides banding in the long soft edge
    alpha = clamp(alpha + (hash(at) - 0.5) * 0.012 * step(0.004, alpha) * (1.0 - body), 0.0, 1.0);
    return half4(half3(clamp(color, 0.0, 1.0)) * alpha, alpha);
}
"""
